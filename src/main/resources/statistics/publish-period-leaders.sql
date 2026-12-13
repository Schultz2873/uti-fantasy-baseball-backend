WITH totals AS (
    SELECT p.period_number, p.minimum_ab, p.minimum_outs, f.player_id, f.role,
           (array_agg(f.source_name ORDER BY g.starts_at DESC, g.game_pk DESC, f.club_id))[1] AS name,
           (array_agg(f.club_id ORDER BY g.starts_at DESC, g.game_pk DESC, f.club_id))[1] AS club_id,
           (array_agg(f.club ORDER BY g.starts_at DESC, g.game_pk DESC, f.club_id))[1] AS club,
           (array_agg(f.club_name ORDER BY g.starts_at DESC, g.game_pk DESC, f.club_id))[1] AS club_name,
           CASE WHEN count(f.runs) = count(*) THEN sum(f.runs) END AS runs,
           CASE WHEN count(f.home_runs) = count(*) THEN sum(f.home_runs) END AS hr,
           CASE WHEN count(f.rbi) = count(*) THEN sum(f.rbi) END AS rbi,
           CASE WHEN count(f.total_bases) = count(*) THEN sum(f.total_bases) END AS tb,
           CASE WHEN count(f.walks) = count(*) THEN sum(f.walks) END AS bb,
           CASE WHEN count(f.steals) = count(*) THEN sum(f.steals) END AS sb,
           CASE WHEN count(f.caught_stealing) = count(*) THEN sum(f.caught_stealing) END AS cs,
           CASE WHEN count(f.hits) = count(*) THEN sum(f.hits) END AS hits,
           CASE WHEN count(f.at_bats) = count(*) THEN sum(f.at_bats) END AS ab,
           CASE WHEN count(f.strikeouts) = count(*) THEN sum(f.strikeouts) END AS k,
           CASE WHEN count(f.earned_runs) = count(*) THEN sum(f.earned_runs) END AS er,
           CASE WHEN count(f.outs) = count(*) THEN sum(f.outs) END AS outs,
           CASE WHEN count(f.saves) = count(*) THEN sum(f.saves) END AS sv,
           CASE WHEN count(f.holds) = count(*) THEN sum(f.holds) END AS holds,
           CASE WHEN count(f.blown_saves) = count(*) THEN sum(f.blown_saves) END AS bs
    FROM mlb_scoring_period p
    JOIN mlb_period_game g ON g.season = :season AND g.starts_at >= p.starts_at AND g.starts_at < p.ends_at
    JOIN mlb_period_game_fact f ON f.game_pk = g.game_pk
    WHERE p.revision_id = :revision
    GROUP BY p.period_number, p.minimum_ab, p.minimum_outs, f.player_id, f.role
), entries AS (
    SELECT t.*, c.category, c.value
    FROM totals t
    CROSS JOIN LATERAL (VALUES
        ('HITTER', 'R', runs), ('HITTER', 'HR', hr), ('HITTER', 'RBI', rbi),
        ('HITTER', 'TB', tb), ('HITTER', 'BB', bb), ('HITTER', 'NSB', sb - cs),
        ('HITTER', 'AVG', CASE WHEN ab >= minimum_ab THEN round(1000 * hits::numeric / NULLIF(ab, 0)) END),
        ('PITCHER', 'K', k), ('PITCHER', 'SV+H', sv + holds - bs),
        ('PITCHER', 'ERA', CASE WHEN outs >= minimum_outs THEN round(2700 * er::numeric / NULLIF(outs, 0)) END),
        ('PITCHER', 'WHIP', CASE WHEN outs >= minimum_outs THEN round(3000 * (bb + hits)::numeric / NULLIF(outs, 0)) END),
        ('PITCHER', 'BAA', CASE WHEN outs >= minimum_outs THEN round(1000 * hits::numeric / NULLIF(ab, 0)) END)
    ) c(role, category, value)
    WHERE c.role = t.role AND c.value IS NOT NULL
), ranked AS (
    SELECT *, dense_rank() OVER (PARTITION BY period_number, category ORDER BY
        CASE WHEN category IN ('ERA', 'WHIP', 'BAA') THEN value ELSE -value END) AS standing
    FROM entries
)
INSERT INTO mlb_period_leader
    (revision_id, period_number, category, player_id, source_name, club_id, club, club_name, value)
SELECT :revision, period_number, category, player_id, name, club_id, club, club_name, value
FROM ranked WHERE standing = 1
