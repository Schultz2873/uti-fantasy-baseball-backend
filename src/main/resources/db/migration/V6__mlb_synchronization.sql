CREATE TABLE mlb_sync_run (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    season integer NOT NULL,
    started_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    finished_at timestamptz,
    status text NOT NULL CHECK (status IN ('RUNNING','IMPORTED','UNCHANGED','PARTIAL','FAILED')),
    detail jsonb NOT NULL DEFAULT '{}'::jsonb
);
CREATE INDEX mlb_sync_run_season_started ON mlb_sync_run (season, started_at DESC);

CREATE TABLE mlb_game_sync_state (
    season integer NOT NULL,
    game_pk integer NOT NULL,
    checked_at timestamptz NOT NULL,
    PRIMARY KEY (season, game_pk)
);
