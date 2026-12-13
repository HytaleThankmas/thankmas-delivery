-- Existing accounts get a token on their next ThankmasNet login.
ALTER TABLE td_players ADD COLUMN session_id uuid;
