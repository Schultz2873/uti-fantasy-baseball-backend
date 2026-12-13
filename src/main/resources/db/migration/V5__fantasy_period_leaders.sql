CREATE TABLE mlb_period_revision (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    season integer NOT NULL CHECK (season >= 2026),
    fantrax_league_id text NOT NULL,
    observed_at timestamptz NOT NULL,
    imported_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    content_hash text NOT NULL,
    UNIQUE (season, observed_at)
);

CREATE TABLE mlb_scoring_period (
    revision_id uuid NOT NULL REFERENCES mlb_period_revision,
    period_number integer NOT NULL CHECK (period_number > 0),
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
    playoff boolean NOT NULL,
    game_count integer NOT NULL DEFAULT 0,
    minimum_ab integer NOT NULL DEFAULT 5,
    minimum_outs integer NOT NULL DEFAULT 9,
    PRIMARY KEY (revision_id, period_number)
);

CREATE TABLE mlb_period_game (
    game_pk integer PRIMARY KEY CHECK (game_pk > 0),
    season integer NOT NULL CHECK (season >= 2026),
    official_date date NOT NULL,
    starts_at timestamptz NOT NULL,
    status text NOT NULL
);
CREATE INDEX mlb_period_game_season_start ON mlb_period_game (season, starts_at);

CREATE TABLE mlb_period_game_fact (
    game_pk integer NOT NULL REFERENCES mlb_period_game ON DELETE CASCADE,
    player_id uuid NOT NULL REFERENCES player,
    role text NOT NULL CHECK (role IN ('HITTER', 'PITCHER')),
    club_id integer NOT NULL CHECK (club_id > 0),
    club text NOT NULL,
    club_name text NOT NULL,
    source_name text NOT NULL,
    runs integer, home_runs integer, rbi integer, total_bases integer,
    walks integer, steals integer, caught_stealing integer, hits integer, at_bats integer,
    strikeouts integer, earned_runs integer, outs integer, saves integer, holds integer, blown_saves integer,
    PRIMARY KEY (game_pk, player_id, role, club_id)
);

CREATE TABLE mlb_period_leader (
    revision_id uuid NOT NULL,
    period_number integer NOT NULL,
    category text NOT NULL,
    player_id uuid NOT NULL REFERENCES player,
    source_name text NOT NULL,
    club_id integer NOT NULL,
    club text NOT NULL,
    club_name text NOT NULL,
    value integer NOT NULL,
    PRIMARY KEY (revision_id, period_number, category, player_id),
    FOREIGN KEY (revision_id, period_number) REFERENCES mlb_scoring_period
);
