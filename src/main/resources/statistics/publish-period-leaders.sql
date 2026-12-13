WITH period_inputs AS (
    SELECT p.period_number, p.minimum_ab, p.minimum_outs, g.starts_at, f.*
    FROM mlb_scoring_period p
    JOIN mlb_period_game g ON g.season = :season AND g.starts_at >= p.starts_at AND g.starts_at < p.ends_at
    JOIN mlb_period_game_fact f ON f.game_pk = g.game_pk
    WHERE p.revision_id = :revision
),
@rank@
INSERT INTO mlb_period_leader
    (revision_id, period_number, category, player_id, source_name, club_id, club, club_name, value)
SELECT :revision, period_number, category, player_id, name, club_id, club, club_name, value
FROM ranked WHERE standing = 1
