ALTER TABLE roster_snapshot ADD COLUMN observed_at timestamptz;
ALTER TABLE roster_snapshot ADD CONSTRAINT roster_snapshot_observed_date
    CHECK (observed_at IS NULL OR (observed_at AT TIME ZONE 'UTC')::date = observed_on);

CREATE TABLE roster_sync_run (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    started_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    finished_at timestamptz,
    source_observed_at timestamptz,
    status text NOT NULL CHECK (status IN ('RUNNING', 'IMPORTED', 'UNCHANGED', 'FAILED')),
    snapshot_id uuid REFERENCES roster_snapshot(id),
    team_count integer,
    entry_count integer,
    player_count integer,
    unresolved_count integer,
    message text
);

CREATE TABLE roster_snapshot_change (
    snapshot_id uuid NOT NULL REFERENCES roster_snapshot(id),
    asset_id uuid NOT NULL REFERENCES player_asset(id),
    kind text NOT NULL CHECK (kind IN ('ADDED', 'DROPPED', 'OWNER_CHANGED', 'POSITION_CHANGED')),
    previous_team_id uuid REFERENCES season_team(id),
    current_team_id uuid REFERENCES season_team(id),
    previous_slot text,
    current_slot text,
    previous_status text,
    current_status text,
    previous_position text,
    current_position text,
    PRIMARY KEY (snapshot_id, asset_id, kind)
);
