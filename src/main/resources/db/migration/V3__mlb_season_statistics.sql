CREATE TABLE mlb_stat_observation (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    source text NOT NULL CHECK (source = 'MLB_STATS_API'),
    game_type text NOT NULL CHECK (game_type = 'R'),
    season integer NOT NULL CHECK (season BETWEEN 2000 AND 9999),
    observed_at timestamptz NOT NULL,
    imported_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    content_hash text NOT NULL CHECK (length(content_hash) = 64),
    batting_count integer NOT NULL CHECK (batting_count > 0),
    pitching_count integer NOT NULL CHECK (pitching_count > 0),
    UNIQUE (season, observed_at)
);

CREATE TABLE mlb_batting_total (
    observation_id uuid NOT NULL REFERENCES mlb_stat_observation(id),
    player_id uuid NOT NULL REFERENCES player(id),
    games_played integer CHECK (games_played >= 0),
    plate_appearances integer CHECK (plate_appearances >= 0),
    at_bats integer CHECK (at_bats >= 0),
    hits integer CHECK (hits >= 0),
    runs integer CHECK (runs >= 0),
    home_runs integer CHECK (home_runs >= 0),
    rbi integer CHECK (rbi >= 0),
    stolen_bases integer CHECK (stolen_bases >= 0),
    caught_stealing integer CHECK (caught_stealing >= 0),
    total_bases integer CHECK (total_bases >= 0),
    strike_outs integer CHECK (strike_outs >= 0),
    base_on_balls integer CHECK (base_on_balls >= 0),
    PRIMARY KEY (observation_id, player_id),
    CHECK (hits <= at_bats AND at_bats <= plate_appearances)
);
CREATE TABLE mlb_pitching_total (
    observation_id uuid NOT NULL REFERENCES mlb_stat_observation(id),
    player_id uuid NOT NULL REFERENCES player(id),
    games_pitched integer CHECK (games_pitched >= 0),
    games_started integer CHECK (games_started >= 0),
    at_bats integer CHECK (at_bats >= 0),
    hits integer CHECK (hits >= 0),
    earned_runs integer CHECK (earned_runs >= 0),
    wins integer CHECK (wins >= 0),
    losses integer CHECK (losses >= 0),
    quality_starts integer CHECK (quality_starts >= 0),
    saves integer CHECK (saves >= 0),
    blown_saves integer CHECK (blown_saves >= 0),
    strike_outs integer CHECK (strike_outs >= 0),
    base_on_balls integer CHECK (base_on_balls >= 0),
    outs integer CHECK (outs >= 0),
    PRIMARY KEY (observation_id, player_id),
    CHECK (hits <= at_bats),
    CHECK (games_started <= games_pitched AND quality_starts <= games_started),
    CHECK (outs IS NOT NULL)
);
