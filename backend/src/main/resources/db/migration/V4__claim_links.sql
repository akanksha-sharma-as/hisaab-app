-- Private invite link per friend: whoever opens it (signed in) becomes that friend. Works once.
ALTER TABLE group_members ADD COLUMN claim_token VARCHAR(40);
CREATE UNIQUE INDEX uq_group_members_claim_token ON group_members (claim_token);
