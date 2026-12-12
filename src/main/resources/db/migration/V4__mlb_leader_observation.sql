ALTER TABLE mlb_stat_observation
    ADD COLUMN export_version integer NOT NULL DEFAULT 1 CHECK (export_version IN (1, 2));

CREATE INDEX mlb_stat_observation_leaders
    ON mlb_stat_observation (season, observed_at DESC) WHERE export_version = 2;

CREATE TABLE mlb_observation_club (
    observation_id uuid NOT NULL REFERENCES mlb_stat_observation,
    mlb_club_id integer NOT NULL CHECK (mlb_club_id > 0),
    name text NOT NULL,
    abbreviation text NOT NULL,
    PRIMARY KEY (observation_id, mlb_club_id)
);

ALTER TABLE mlb_batting_total
    ADD COLUMN hit_by_pitch integer CHECK (hit_by_pitch >= 0),
    ADD COLUMN sacrifice_flies integer CHECK (sacrifice_flies >= 0),
    ADD COLUMN doubles integer CHECK (doubles >= 0),
    ADD COLUMN triples integer CHECK (triples >= 0),
    ADD COLUMN average_milli integer CHECK (average_milli BETWEEN 0 AND 1000),
    ADD COLUMN display_club_id integer,
    ADD COLUMN source_order integer CHECK (source_order >= 0),
    ADD COLUMN source_name text,
    ADD FOREIGN KEY (observation_id, display_club_id) REFERENCES mlb_observation_club,
    ADD UNIQUE (observation_id, source_order);

ALTER TABLE mlb_pitching_total
    ADD COLUMN holds integer CHECK (holds >= 0),
    ADD COLUMN era_centi integer CHECK (era_centi >= 0),
    ADD COLUMN whip_milli integer CHECK (whip_milli >= 0),
    ADD COLUMN average_against_milli integer CHECK (average_against_milli BETWEEN 0 AND 1000),
    ADD COLUMN display_club_id integer,
    ADD COLUMN source_order integer CHECK (source_order >= 0),
    ADD COLUMN source_name text,
    ADD FOREIGN KEY (observation_id, display_club_id) REFERENCES mlb_observation_club,
    ADD UNIQUE (observation_id, source_order);

CREATE TABLE mlb_batting_club (
    observation_id uuid NOT NULL,
    player_id uuid NOT NULL,
    mlb_club_id integer NOT NULL,
    PRIMARY KEY (observation_id, player_id, mlb_club_id),
    FOREIGN KEY (observation_id, player_id) REFERENCES mlb_batting_total,
    FOREIGN KEY (observation_id, mlb_club_id) REFERENCES mlb_observation_club
);

CREATE TABLE mlb_pitching_club (
    observation_id uuid NOT NULL,
    player_id uuid NOT NULL,
    mlb_club_id integer NOT NULL,
    PRIMARY KEY (observation_id, player_id, mlb_club_id),
    FOREIGN KEY (observation_id, player_id) REFERENCES mlb_pitching_total,
    FOREIGN KEY (observation_id, mlb_club_id) REFERENCES mlb_observation_club
);
