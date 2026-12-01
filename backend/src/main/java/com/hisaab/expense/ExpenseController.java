package com.hisaab.expense;

import com.hisaab.group.GroupDtos.GroupDetail;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Every change returns the whole refreshed group, so the app redraws from one answer. */
@RestController
public class ExpenseController {

    private final ExpenseService expenseService;

    public ExpenseController(ExpenseService expenseService) {
        this.expenseService = expenseService;
    }

    @PostMapping("/api/groups/{groupId}/expenses")
    public GroupDetail create(@AuthenticationPrincipal Long userId, @PathVariable Long groupId,
                              @Valid @RequestBody ExpenseRequest request) {
        return expenseService.save(groupId, null, userId, request);
    }

    @PutMapping("/api/groups/{groupId}/expenses/{expenseId}")
    public GroupDetail update(@AuthenticationPrincipal Long userId, @PathVariable Long groupId,
                              @PathVariable Long expenseId, @Valid @RequestBody ExpenseRequest request) {
        return expenseService.save(groupId, expenseId, userId, request);
    }

    @DeleteMapping("/api/groups/{groupId}/expenses/{expenseId}")
    public GroupDetail delete(@AuthenticationPrincipal Long userId, @PathVariable Long groupId,
                              @PathVariable Long expenseId) {
        return expenseService.delete(groupId, expenseId, userId);
    }
}
