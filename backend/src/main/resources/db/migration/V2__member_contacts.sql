-- Optional contact details when adding a friend.
-- invite_email: the friend's spot is linked to their account when they sign up (or at once if they already have one).
-- phone: only used to open a WhatsApp chat with the invite link. Never used for login.
ALTER TABLE group_members ADD COLUMN invite_email VARCHAR(254);
ALTER TABLE group_members ADD COLUMN phone VARCHAR(15);

CREATE INDEX idx_group_members_invite_email ON group_members (invite_email);
