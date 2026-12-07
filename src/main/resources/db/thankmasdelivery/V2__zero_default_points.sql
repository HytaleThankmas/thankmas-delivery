UPDATE td_players SET points = 0 WHERE points IS NULL;
ALTER TABLE td_players ALTER COLUMN points SET DEFAULT 0;
ALTER TABLE td_players ALTER COLUMN points SET NOT NULL;
