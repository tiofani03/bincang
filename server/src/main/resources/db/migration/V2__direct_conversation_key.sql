ALTER TABLE conversations ADD COLUMN direct_key VARCHAR(73);
CREATE UNIQUE INDEX idx_conversations_direct_key ON conversations(direct_key);
