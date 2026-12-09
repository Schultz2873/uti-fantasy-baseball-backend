package com.uti.fantasybaseball.importing;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

final class RosterChanges {
    private RosterChanges() {}

    static void record(JdbcClient jdbc, UUID previous, UUID current) {
        jdbc.sql("""
            WITH before_rows AS (SELECT * FROM roster_entry WHERE snapshot_id = :previous),
                 after_rows AS (SELECT * FROM roster_entry WHERE snapshot_id = :current)
            INSERT INTO roster_snapshot_change (snapshot_id, asset_id, kind, previous_team_id, current_team_id,
                previous_slot, current_slot, previous_status, current_status, previous_position, current_position)
            SELECT :current, coalesce(b.asset_id, a.asset_id), changes.kind, b.season_team_id, a.season_team_id,
                b.slot, a.slot, b.status, a.status, b.position, a.position
            FROM before_rows b FULL JOIN after_rows a USING (asset_id)
            CROSS JOIN LATERAL (VALUES
                ('ADDED', b.asset_id IS NULL),
                ('DROPPED', a.asset_id IS NULL),
                ('OWNER_CHANGED', b.season_team_id <> a.season_team_id),
                ('POSITION_CHANGED', b.asset_id IS NOT NULL AND a.asset_id IS NOT NULL
                    AND (b.slot, b.position, b.status) IS DISTINCT FROM (a.slot, a.position, a.status))
            ) AS changes(kind, changed)
            WHERE changes.changed
            """).param("previous", previous).param("current", current).update();
    }
}
