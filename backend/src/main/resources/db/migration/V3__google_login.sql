-- Sign in with Google: an account may have no password, and is matched by Google's stable user id.
ALTER TABLE users ALTER COLUMN password_hash DROP NOT NULL;
ALTER TABLE users ADD COLUMN google_sub VARCHAR(255);
CREATE UNIQUE INDEX uq_users_google_sub ON users (google_sub);
