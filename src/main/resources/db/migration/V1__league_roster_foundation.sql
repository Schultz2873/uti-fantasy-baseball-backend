CREATE TABLE league (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    slug text NOT NULL UNIQUE,
    display_name text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE season (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    league_id uuid NOT NULL REFERENCES league,
    year integer NOT NULL CHECK (year BETWEEN 1900 AND 9999),
    status text NOT NULL CHECK (status IN ('PLANNED', 'ACTIVE', 'COMPLETED')),
    source_system text NOT NULL,
    source_league_id text,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (league_id, year),
    UNIQUE (source_system, source_league_id),
    UNIQUE (id, league_id)
);

CREATE TABLE team (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    league_id uuid NOT NULL REFERENCES league,
    slug text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (league_id, slug),
    UNIQUE (id, league_id)
);

CREATE TABLE season_team (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    season_id uuid NOT NULL,
    league_id uuid NOT NULL,
    team_id uuid NOT NULL,
    display_name text NOT NULL,
    legacy_slug text NOT NULL,
    source_team_id text,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (season_id, league_id) REFERENCES season (id, league_id),
    FOREIGN KEY (team_id, league_id) REFERENCES team (id, league_id),
    UNIQUE (id, season_id),
    UNIQUE (season_id, team_id),
    UNIQUE (season_id, legacy_slug),
    UNIQUE (season_id, source_team_id)
);

CREATE TABLE season_team_alias (
    season_team_id uuid NOT NULL REFERENCES season_team,
    source_system text NOT NULL,
    alias text NOT NULL,
    PRIMARY KEY (season_team_id, source_system, alias)
);

CREATE TABLE player (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    display_name text NOT NULL,
    birth_date date,
    mlb_id bigint UNIQUE CHECK (mlb_id > 0),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX player_search_order ON player (lower(display_name), id);

CREATE TABLE player_asset (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    player_id uuid NOT NULL REFERENCES player,
    role text NOT NULL CHECK (role IN ('HITTER', 'PITCHER')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (player_id, role)
);

CREATE TABLE player_asset_identifier (
    asset_id uuid NOT NULL REFERENCES player_asset,
    source_system text NOT NULL,
    external_id text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (source_system, external_id)
);
CREATE INDEX player_asset_identifier_asset ON player_asset_identifier (asset_id);

CREATE TABLE roster_snapshot (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    season_id uuid NOT NULL REFERENCES season,
    source_system text NOT NULL,
    observed_on date NOT NULL,
    imported_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    content_hash text NOT NULL CHECK (length(content_hash) = 64),
    source_reference text NOT NULL,
    UNIQUE (id, season_id),
    UNIQUE (season_id, source_system, observed_on, content_hash)
);
CREATE INDEX roster_snapshot_latest ON roster_snapshot (season_id, observed_on DESC, imported_at DESC, id DESC);

CREATE TABLE roster_snapshot_team (
    snapshot_id uuid NOT NULL,
    season_id uuid NOT NULL,
    season_team_id uuid NOT NULL,
    source_team_name text NOT NULL,
    PRIMARY KEY (snapshot_id, season_team_id),
    FOREIGN KEY (snapshot_id, season_id) REFERENCES roster_snapshot (id, season_id),
    FOREIGN KEY (season_team_id, season_id) REFERENCES season_team (id, season_id)
);

CREATE TABLE roster_entry (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    snapshot_id uuid NOT NULL,
    season_team_id uuid NOT NULL,
    asset_id uuid NOT NULL REFERENCES player_asset,
    slot text NOT NULL,
    status text NOT NULL CHECK (status IN ('ACTIVE', 'RESERVE', 'INJURED_RESERVE', 'MINORS')),
    source_name text NOT NULL,
    mlb_team text NOT NULL,
    position text NOT NULL,
    display_order integer NOT NULL CHECK (display_order >= 0),
    FOREIGN KEY (snapshot_id, season_team_id) REFERENCES roster_snapshot_team,
    UNIQUE (snapshot_id, asset_id),
    UNIQUE (snapshot_id, season_team_id, display_order)
);
