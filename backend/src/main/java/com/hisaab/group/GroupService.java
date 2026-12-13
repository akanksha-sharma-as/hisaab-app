package com.hisaab.group;

import com.hisaab.common.ApiException;
import com.hisaab.expense.BalanceCalculator;
import com.hisaab.expense.BalanceCalculator.Line;
import com.hisaab.expense.Expense;
import com.hisaab.expense.ExpenseKind;
import com.hisaab.expense.ExpenseRepository;
import com.hisaab.expense.ExpenseSplitRepository;
import com.hisaab.group.GroupDtos.AddMemberRequest;
import com.hisaab.group.GroupDtos.ClaimPreview;
import com.hisaab.group.GroupDtos.CreateGroupRequest;
import com.hisaab.group.GroupDtos.ExpenseView;
import com.hisaab.group.GroupDtos.GroupDetail;
import com.hisaab.group.GroupDtos.GroupSummary;
import com.hisaab.group.GroupDtos.InvitePreview;
import com.hisaab.group.GroupDtos.MemberView;
import com.hisaab.group.GroupDtos.TransferView;
import com.hisaab.group.GroupDtos.UpdateGroupRequest;
import com.hisaab.user.User;
import com.hisaab.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class GroupService {

    public static final Set<String> CURRENCIES = Set.of("INR", "USD", "EUR", "GBP", "AED", "SGD", "CAD", "AUD");
    private static final int MAX_MEMBERS = 50;
    private static final String CODE_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final ExpenseGroupRepository groups;
    private final GroupMemberRepository members;
    private final ExpenseRepository expenses;
    private final ExpenseSplitRepository splits;
    private final UserRepository users;
    private final Clock clock;

    public GroupService(ExpenseGroupRepository groups, GroupMemberRepository members, ExpenseRepository expenses,
                        ExpenseSplitRepository splits, UserRepository users, Clock clock) {
        this.groups = groups;
        this.members = members;
        this.expenses = expenses;
        this.splits = splits;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<GroupSummary> list(Long userId) {
        List<GroupSummary> result = new ArrayList<>();
        for (GroupMember me : members.findByUserId(userId)) {
            groups.findById(me.getGroupId()).ifPresent(group -> {
                List<GroupMember> all = members.findByGroupIdOrderByIdAsc(group.getId());
                Map<Long, Long> net = netBalances(all, expenses.findByGroupIdOrderBySpentOnDescIdDesc(group.getId()));
                result.add(new GroupSummary(group.getId(), group.getName(), group.getCurrency(), all.size(),
                        net.getOrDefault(me.getId(), 0L)));
            });
        }
        result.sort(Comparator.comparing(GroupSummary::id).reversed());
        return result;
    }

    @Transactional
    public GroupDetail create(Long userId, CreateGroupRequest request) {
        User user = users.findById(userId).orElseThrow();
        ExpenseGroup group = groups.save(new ExpenseGroup(request.name().trim(), currency(request.currency()),
                newInviteCode(), userId, clock.instant()));

        members.save(new GroupMember(group.getId(), cut(user.getName()), userId, clock.instant()));
        return buildDetail(group, userId);
    }

    /** Not read-only: friends added before private links existed get their link here. */
    @Transactional
    public GroupDetail detail(Long groupId, Long userId) {
        requireMember(groupId, userId);
        return buildDetail(groups.findById(groupId).orElseThrow(), userId);
    }

    @Transactional
    public GroupDetail update(Long groupId, Long userId, UpdateGroupRequest request) {
        requireMember(groupId, userId);
        ExpenseGroup group = groups.findById(groupId).orElseThrow();
        group.setName(request.name().trim());
        group.setCurrency(currency(request.currency()));
        return buildDetail(group, userId);
    }

    /** Only the person who made the group can delete it, because it erases everyone's records. */
    @Transactional
    public void delete(Long groupId, Long userId) {
        requireMember(groupId, userId);
        ExpenseGroup group = groups.findById(groupId).orElseThrow();
        if (!group.getCreatedBy().equals(userId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_CREATOR", "Only the person who made the group can delete it.");
        }
        expenses.deleteAll(expenses.findByGroupIdOrderBySpentOnDescIdDesc(groupId));
        expenses.flush();
        members.deleteAll(members.findByGroupIdOrderByIdAsc(groupId));
        members.flush();
        groups.delete(group);
    }

    /**
     * Adds a friend by name plus a phone number or an email (either one).
     * Every new friend gets a private invite link; whoever opens it (signed in) becomes this friend, once.
     * With an email, the spot is also reserved for it: if that person already signs in with Google using it,
     * they are linked at once; otherwise when they first do. A password account never proved its email,
     * so it doesn't get email-reserved spots (it can still use the private link).
     */
    @Transactional
    public GroupDetail addMember(Long groupId, Long userId, AddMemberRequest request) {
        requireMember(groupId, userId);
        List<GroupMember> all = members.findByGroupIdOrderByIdAsc(groupId);
        if (all.size() >= MAX_MEMBERS) {
            throw ApiException.badRequest("GROUP_FULL", "A group can have at most " + MAX_MEMBERS + " members.");
        }
        String name = cut(request.name());
        if (name.isEmpty()) {
            throw ApiException.badRequest("NAME_REQUIRED", "Enter a name.");
        }
        if (nameTaken(all, name)) {
            throw ApiException.badRequest("NAME_TAKEN", "That name is already in the group.");
        }
        GroupMember member = new GroupMember(groupId, name, null, clock.instant());
        String email = optionalEmail(request.email());
        String phone = normalizePhone(request.phone());
        requireContact(email, phone);
        if (email != null) {
            reserveFor(member, email, all);
        }
        member.setPhone(phone);
        if (member.getUserId() == null) {
            member.setClaimToken(newClaimToken());
        }
        members.save(member);
        return buildDetail(groups.findById(groupId).orElseThrow(), userId);
    }

    /** Gives a spot nobody has joined yet a phone number or an email. */
    @Transactional
    public GroupDetail setMemberContact(Long groupId, Long userId, Long memberId, String rawEmail, String rawPhone) {
        requireMember(groupId, userId);
        GroupMember member = members.findById(memberId)
                .filter(m -> m.getGroupId().equals(groupId))
                .orElseThrow(() -> ApiException.notFound("MEMBER_NOT_FOUND", "That member isn't in this group."));
        if (member.getUserId() != null) {
            throw ApiException.badRequest("MEMBER_JOINED", "This friend has already joined.");
        }
        String email = optionalEmail(rawEmail);
        String phone = normalizePhone(rawPhone);
        requireContact(email, phone);
        if (email != null) {
            List<GroupMember> others = members.findByGroupIdOrderByIdAsc(groupId).stream()
                    .filter(m -> !m.getId().equals(memberId))
                    .toList();
            reserveFor(member, email, others);
            if (member.getUserId() != null) {
                member.setClaimToken(null);
            }
        }
        if (phone != null) {
            member.setPhone(phone);
        }
        return buildDetail(groups.findById(groupId).orElseThrow(), userId);
    }

    /** Reserves the spot for an email, and links it at once if that person already signs in with Google. */
    private void reserveFor(GroupMember member, String email, List<GroupMember> others) {
        if (others.stream().anyMatch(m -> email.equalsIgnoreCase(m.getInviteEmail()))) {
            throw ApiException.badRequest("EMAIL_IN_GROUP", "Someone with that email is already in the group.");
        }
        Optional<User> existing = users.findByEmail(email);
        if (existing.isPresent()) {
            Long friendId = existing.get().getId();
            if (others.stream().anyMatch(m -> friendId.equals(m.getUserId()))) {
                throw ApiException.badRequest("ALREADY_IN_GROUP", "That person is already in the group.");
            }
            if (isVerified(existing.get())) {
                member.setUserId(friendId);
            }
        }
        member.setInviteEmail(email);
    }

    /** Only Google sign-in proves someone owns their email. */
    private static boolean isVerified(User user) {
        return user.getGoogleSub() != null;
    }

    /** Called after a Google sign-in: gives the account every spot that was waiting for its email. */
    @Transactional
    public void linkWaitingSpots(Long userId, String email) {
        for (GroupMember spot : members.findByInviteEmailAndUserIdIsNull(email)) {
            if (members.findByGroupIdAndUserId(spot.getGroupId(), userId).isEmpty()) {
                spot.setUserId(userId);
                spot.setClaimToken(null);
                members.flush();
            }
        }
    }

    /** Only a member who hasn't joined and isn't part of any expense can be removed, so balances never break. */
    @Transactional
    public GroupDetail removeMember(Long groupId, Long userId, Long memberId) {
        requireMember(groupId, userId);
        GroupMember member = members.findById(memberId)
                .filter(m -> m.getGroupId().equals(groupId))
                .orElseThrow(() -> ApiException.notFound("MEMBER_NOT_FOUND", "That member isn't in this group."));
        if (member.getUserId() != null) {
            throw ApiException.badRequest("MEMBER_JOINED", "This friend has joined the group and can't be removed.");
        }
        if (expenses.existsByPaidByMemberId(memberId) || splits.existsByMemberId(memberId)) {
            throw ApiException.badRequest("MEMBER_IN_USE", "This friend is part of an expense. Delete those expenses first.");
        }
        members.delete(member);
        return buildDetail(groups.findById(groupId).orElseThrow(), userId);
    }

    @Transactional
    public GroupDetail resetInvite(Long groupId, Long userId) {
        requireMember(groupId, userId);
        ExpenseGroup group = groups.findById(groupId).orElseThrow();
        group.setInviteCode(newInviteCode());
        return buildDetail(group, userId);
    }

    /**
     * What someone sees on opening an invite link. They can only join as themselves, or take a spot that was
     * reserved for their own Google-checked email. Picking someone else's name is not possible.
     */
    @Transactional(readOnly = true)
    public InvitePreview invitePreview(String code, Long userId) {
        ExpenseGroup group = byInvite(code);
        User me = users.findById(userId).orElseThrow();
        boolean already = members.findByGroupIdAndUserId(group.getId(), userId).isPresent();
        List<MemberView> open = members.findByGroupIdOrderByIdAsc(group.getId()).stream()
                .filter(m -> canTake(m, me))
                .map(m -> new MemberView(m.getId(), m.getDisplayName(), false, false, null, null, null, null))
                .toList();
        return new InvitePreview(group.getId(), group.getName(), already, open);
    }

    @Transactional
    public GroupDetail join(String code, Long userId, Long memberId) {
        ExpenseGroup group = byInvite(code);
        if (members.findByGroupIdAndUserId(group.getId(), userId).isPresent()) {
            return buildDetail(group, userId);
        }
        List<GroupMember> all = members.findByGroupIdOrderByIdAsc(group.getId());
        if (memberId != null) {
            User me = users.findById(userId).orElseThrow();
            GroupMember spot = all.stream()
                    .filter(m -> m.getId().equals(memberId) && canTake(m, me))
                    .findFirst()
                    .orElseThrow(() -> ApiException.badRequest("SPOT_TAKEN",
                            "That spot isn't yours. Join as yourself instead."));
            spot.setUserId(userId);
        } else {
            if (all.size() >= MAX_MEMBERS) {
                throw ApiException.badRequest("GROUP_FULL", "This group is full.");
            }
            String base = cut(users.findById(userId).orElseThrow().getName());
            String name = base;
            for (int n = 2; nameTaken(all, name); n++) {
                name = cut(base) + " " + n;
            }
            members.save(new GroupMember(group.getId(), name, userId, clock.instant()));
        }
        return buildDetail(group, userId);
    }

    /** What a friend sees on opening their private invite link. */
    @Transactional(readOnly = true)
    public ClaimPreview claimPreview(String code, Long userId) {
        GroupMember spot = byClaim(code);
        if (spot == null) {
            return new ClaimPreview(null, null, null, false, false);
        }
        ExpenseGroup group = groups.findById(spot.getGroupId()).orElseThrow();
        boolean already = members.findByGroupIdAndUserId(group.getId(), userId).isPresent();
        return new ClaimPreview(group.getId(), group.getName(), spot.getDisplayName(), already, true);
    }

    /** Opening the private link makes the signed-in person this friend. The link then stops working. */
    @Transactional
    public GroupDetail claim(String code, Long userId) {
        GroupMember spot = byClaim(code);
        if (spot == null) {
            throw ApiException.badRequest("LINK_USED",
                    "This invite link was already used. Ask your friend to send you a new invite.");
        }
        ExpenseGroup group = groups.findById(spot.getGroupId()).orElseThrow();
        if (members.findByGroupIdAndUserId(group.getId(), userId).isPresent()) {
            throw ApiException.badRequest("ALREADY_IN_GROUP", "You're already in this group.");
        }
        spot.setUserId(userId);
        spot.setClaimToken(null);
        members.flush();
        return buildDetail(group, userId);
    }

    private GroupMember byClaim(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return members.findByClaimToken(code.trim()).filter(m -> m.getUserId() == null).orElse(null);
    }

    /** A spot can be taken only by the Google-checked account whose email it was reserved for. */
    private static boolean canTake(GroupMember spot, User me) {
        return spot.getUserId() == null && spot.getInviteEmail() != null && isVerified(me)
                && spot.getInviteEmail().equalsIgnoreCase(me.getEmail());
    }

    /** The caller's member row in the group. Non-members get "not found" so groups can't be discovered. */
    public GroupMember requireMember(Long groupId, Long userId) {
        return members.findByGroupIdAndUserId(groupId, userId)
                .orElseThrow(() -> ApiException.notFound("GROUP_NOT_FOUND", "Group not found."));
    }

    GroupDetail buildDetail(ExpenseGroup group, Long userId) {
        List<GroupMember> all = members.findByGroupIdOrderByIdAsc(group.getId());
        List<Expense> list = expenses.findByGroupIdOrderBySpentOnDescIdDesc(group.getId());
        Long myId = all.stream().filter(m -> userId.equals(m.getUserId())).map(GroupMember::getId).findFirst().orElse(null);
        Map<Long, String> accountEmails = new HashMap<>();
        users.findAllById(all.stream().map(GroupMember::getUserId).filter(id -> id != null).toList())
                .forEach(u -> accountEmails.put(u.getId(), u.getEmail()));
        for (GroupMember m : all) {
            if (m.getUserId() == null && m.getClaimToken() == null) {
                m.setClaimToken(newClaimToken());
            }
        }

        List<MemberView> memberViews = all.stream()
                .map(m -> new MemberView(m.getId(), m.getDisplayName(), m.getUserId() != null, m.getId().equals(myId),
                        m.getUserId() == null ? m.getInviteEmail() : null, m.getUserId() == null ? m.getPhone() : null,
                        m.getUserId() == null ? m.getClaimToken() : null,
                        m.getUserId() == null ? null : accountEmails.get(m.getUserId())))
                .toList();
        List<ExpenseView> expenseViews = list.stream()
                .map(e -> new ExpenseView(e.getId(), e.getKind().name(), e.getDescription(), e.getAmountPaise(),
                        e.getPaidByMemberId(), e.getSplitMode().name(), e.getSpentOn(), e.sharesByMember()))
                .toList();
        Map<Long, Long> net = netBalances(all, list);
        List<TransferView> settlements = BalanceCalculator.settle(net).stream()
                .map(t -> new TransferView(t.from(), t.to(), t.amountPaise()))
                .toList();
        long total = list.stream().filter(e -> e.getKind() == ExpenseKind.EXPENSE).mapToLong(Expense::getAmountPaise).sum();

        return new GroupDetail(group.getId(), group.getName(), group.getCurrency(), group.getInviteCode(), myId,
                group.getCreatedBy().equals(userId), memberViews, expenseViews, net, settlements, total);
    }

    private static Map<Long, Long> netBalances(List<GroupMember> all, List<Expense> list) {
        List<Line> lines = list.stream()
                .map(e -> new Line(e.getPaidByMemberId(), e.getAmountPaise(), e.sharesByMember()))
                .toList();
        return BalanceCalculator.net(all.stream().map(GroupMember::getId).toList(), lines);
    }

    private ExpenseGroup byInvite(String code) {
        return groups.findByInviteCode(code == null ? "" : code.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> ApiException.notFound("INVITE_NOT_FOUND", "This invite link is wrong or was reset."));
    }

    private String newClaimToken() {
        String code;
        do {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 24; i++) {
                sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
            }
            code = sb.toString();
        } while (members.findByClaimToken(code).isPresent());
        return code;
    }

    private String newInviteCode() {
        String code;
        do {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) {
                sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
            }
            code = sb.toString();
        } while (groups.existsByInviteCode(code));
        return code;
    }

    private static String currency(String raw) {
        String code = raw == null || raw.isBlank() ? "INR" : raw.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCIES.contains(code)) {
            throw ApiException.badRequest("BAD_CURRENCY", "Pick one of: " + String.join(", ", CURRENCIES.stream().sorted().toList()));
        }
        return code;
    }

    private static void requireContact(String email, String phone) {
        if (email == null && phone == null) {
            throw ApiException.badRequest("CONTACT_REQUIRED", "Enter their phone number or email.");
        }
    }

    private static String optionalEmail(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String email = raw.trim().toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(email).matches()) {
            throw ApiException.badRequest("BAD_EMAIL", "That email doesn't look right.");
        }
        return email;
    }

    /** Keeps digits only. A 10-digit number is treated as Indian (+91). Result is like 919876543210. */
    static String normalizePhone(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        if (digits.length() == 10) {
            digits = "91" + digits;
        }
        if (digits.length() < 11 || digits.length() > 15) {
            throw ApiException.badRequest("BAD_PHONE", "Enter a 10-digit mobile number, or include the country code.");
        }
        return digits;
    }

    private static boolean nameTaken(List<GroupMember> all, String name) {
        return all.stream().anyMatch(m -> m.getDisplayName().equalsIgnoreCase(name));
    }

    private static String cut(String name) {
        String trimmed = name.trim().replaceAll("\\s+", " ");
        return trimmed.length() > 36 ? trimmed.substring(0, 36) : trimmed;
    }
}
