CREATE TABLE td_players (
    owner uuid PRIMARY KEY,
    name text NOT NULL,
    talked boolean NOT NULL DEFAULT false,
    outcome text NOT NULL DEFAULT 'NONE',
    score bigint NOT NULL DEFAULT 0 CHECK (score >= 0),
    points integer CHECK (points >= 0),
    last_finished uuid
);
