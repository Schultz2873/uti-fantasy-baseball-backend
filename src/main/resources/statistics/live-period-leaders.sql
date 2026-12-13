WITH overlay_games AS (
    SELECT g.* FROM jsonb_to_recordset(CAST(:games AS jsonb))
        AS g("gamePk" integer, "startsAt" timestamptz, facts jsonb)
    WHERE g."startsAt" >= :start AND g."startsAt" < :end
        AND NOT EXISTS (SELECT 1 FROM mlb_period_game b WHERE b.game_pk = g."gamePk")
), base_games AS (
    SELECT game_pk, starts_at FROM mlb_period_game
    WHERE season = :season AND starts_at >= :start AND starts_at < :end
), coverage AS (
    SELECT (SELECT count(*) FROM overlay_games)::integer AS overlay_count,
        ((SELECT count(*) FROM overlay_games) + (SELECT count(*) FROM base_games))::integer AS game_count
), facts AS (
    SELECT b.game_pk, b.starts_at, p.mlb_id AS player_id, f.role, f.club_id, f.club, f.club_name,
        f.source_name, f.runs, f.home_runs, f.rbi, f.total_bases, f.walks, f.steals, f.caught_stealing,
        f.hits, f.at_bats, f.strikeouts, f.earned_runs, f.outs, f.saves, f.holds, f.blown_saves
    FROM base_games b JOIN mlb_period_game_fact f USING (game_pk) JOIN player p ON p.id = f.player_id
    UNION ALL
    SELECT g."gamePk", g."startsAt", f."mlbId", f.role, f."clubId", f.club, f."clubName",
        f.name, f.runs, f."homeRuns", f.rbi, f."totalBases", f."baseOnBalls", f."stolenBases", f."caughtStealing",
        f.hits, f."atBats", f."strikeOuts", f."earnedRuns", f.outs, f.saves, f.holds, f."blownSaves"
    FROM overlay_games g CROSS JOIN LATERAL jsonb_to_recordset(g.facts) AS f(
        "mlbId" bigint, role text, "clubId" integer, club text, "clubName" text, name text,
        runs integer, "homeRuns" integer, rbi integer, "totalBases" integer, "baseOnBalls" integer,
        "stolenBases" integer, "caughtStealing" integer, hits integer, "atBats" integer, "strikeOuts" integer,
        "earnedRuns" integer, outs integer, saves integer, holds integer, "blownSaves" integer)
), period_inputs AS (
    SELECT f.*, CAST(:period AS integer) AS period_number,
        greatest(5, ceil(c.game_count * 10 / 90.0)::integer) AS minimum_ab,
        greatest(9, ceil(c.game_count * 15 / 90.0)::integer) AS minimum_outs
    FROM facts f CROSS JOIN coverage c
),
@rank@
SELECT c.overlay_count, c.game_count, r.category AS label, r.value, r.player_id AS id, r.name,
    r.club_id AS mlb_club_id, r.club_name AS mlb_club_name, r.club AS mlb_club_abbreviation,
    t.display_name AS owner
FROM coverage c LEFT JOIN ranked r ON r.standing = 1 AND c.overlay_count > 0
LEFT JOIN player p ON p.mlb_id = r.player_id
LEFT JOIN player_asset a ON a.player_id = p.id AND a.role = r.role
LEFT JOIN roster_entry e ON e.asset_id = a.id AND e.snapshot_id = :snapshot
LEFT JOIN season_team t ON t.id = e.season_team_id
ORDER BY r.category, r.player_id
