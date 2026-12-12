# Phase 5A · Centralized baseball data

Phase 5A imports MLB regular-season player totals locally. The public Team lineup, roster worker, static exports, and trade algorithms retain their existing publication paths. Inventory counts describe checked-in snapshots, not live league totals.

## Source inventory

Paths are relative to the frontend checkout unless indicated. Scheduled frequencies are UTC. “Static” includes manually curated files with no scheduled import found.

| Dataset and files | Provider, collection, coverage | Grain, identifiers and size | Consumers, gaps and storage plan |
| --- | --- | --- | --- |
| Raw MLB batting and pitching via `scripts/player-values/update-mlb-stat-values.mjs` | MLB Stats API sports/1 regular-season totals and pitching advanced splits. Existing weekly model job; collector currently targets 2024–26. Raw split JSON is fetched rather than checked in. | MLB ID, season, batting/pitching group; verified: 742/855 batting/pitching in 2024, 765/873 in 2025, 751/868 in 2026. | Trade model input; raw season totals are the V3 source. Separate batting/pitching relations with immutable observation revisions. No daily lines in the existing pipeline. |
| `data/mlb-stat-snapshot.js` | Same collector; 2024/25/26 weights; snapshot 2026-12-03, model 1; weekly. | ES module, 1,062 MLB-ID/role samples. | Trade stat ratings. Fractional weighted counts and exposure filters cannot reconstruct raw stats; later model-run and evaluation tables. |
| `data/fantrax-player-scores*.js` | User-provided Fantrax league exports via `import-fantrax-player-scores.mjs`; 2024–26, imported Nov 1 2026; manual. | ES modules, 1,177 rows per stored edition; source player ID/name where provided. | Trade analysis/score reports. Inspect identical counts and source completeness independently before publishing; separate source fantasy season score from MLB raw stats. |
| `data/fantraxhq-rankings.js`, `data/fantasypros-dynasty.js` | Weekly provider scripts; FantraxHQ Roto edition Sep 8 2026, fetched Dec 3; FantasyPros checked-in edition empty. | ES modules, 578 FantraxHQ rows; 0 FantasyPros rows. Name/team/position matching where stable IDs are absent. | Trade/draft and dynasty reports. Preserve source rankings, ties and evidence for identity links; rank editions and asset rows. |
| `data/player-values.js`, `data/players.js`, `exports/dynasty-top-500.*`, `exports/dynasty-ratings-audit.md` | Existing model, source ranks and curated inputs; scripts in player-values/reports; generated and manual. | 775 legacy value tuples; 671 raw catalog rows, 775 evaluated entries, and top-500 report extracts. Name/aliases and any provider IDs; model version inconsistent across legacy files. | Team cornerstones/trade/draft and reports. Version valuations with model, inputs, league scoring and asset IDs; keep reports reproducible from the inputs. |
| `data/weekly-team-stats.{js,csv}`, `history/2026-playoffs.js` under data | Fantrax importer `import-fantrax.js`, Mon/Tue; 2026 full campaign. | 224 team-weeks and 3 postseason rounds; team/opponent names, week and categories; source team IDs available for new Fantrax pulls. | Standings, odds, recaps, records, Robot Locker. Store team-week counts/rate components and matchup/category outcomes at season/period grain; preserve pairing and playoff context. |
| `data/history/202{3,4,5}-yahoo-weekly-team-stats.{js,csv}` | Archived Yahoo exports, static. | 232, 236, 226 team-week rows; canonical and original edition-specific team/opponent names. | Intelligence, Team history, records and awards. Historical category definitions and missing inputs need per-season provenance; use franchise aliases and imported weekly/matchup facts. |
| `data/history/season-results.js` | Curated results; 2022–26; static. | Five summary records with standings where present; source team names. | Team profiles, records, home winner. Store placement and postseason outcomes under season/team and retain incomplete coverage. |
| `data/rosters.js`, `data/fantasy-owners.js`, backend V1/V2 | Fantrax 2027 roster export daily and private Railway worker daily; older name-based ownership map. | 10 teams, 397 V1/V2 assets, separate provider IDs/last observation; legacy JS uses name/MLB ID. | Team, home leaders, trade/draft. PostgreSQL source already exists. Keep legacy map as fallback; ownership belongs to snapshot and fantasy asset. |
| `data/show-ratings.js` | MLB The Show 26 card collector, daily job; 2026-11-27 snapshot. | 2,075 rating keys and 139 name corrections; normalized names and club variants. | Lineups and dynasty/valuation inputs. Separate rating edition and player/card rows; retain ambiguous names, platform and edition. |
| `data/cornerstone-scores.js` | Derived report `export-cornerstone-scores.mjs`; regenerate on demand. | 579 name/alias-score rows; stable IDs/model metadata incomplete. | Team cornerstones. Store versioned model result once inputs and replay parity are documented. |
| `data/draft-order.js`, Draft Night browser state | 2027 commissioner order and local draft application, static/manual. | 10 pick slots; team labels; browser-local events. No authoritative historical pick archive file found. | Home and Draft Night. Later separate draft session, pick and event tables after review of exports and authorization. |
| `data/team-logos.js`, history aliases/results, backend franchise tables | Site/league maintained; static, multi-season labels. | Team name to image map; franchise and season-team UUIDs in backend. | Shared team views. Reuse franchise, season_team and alias tables; logos belong to approved public metadata. |
| `data/all-stars.js`, `homerun-pool.js`, `prize-money.js`, `recaps.js`, `public/archive` | League-curated manually. Home run pool 2026 and archived recaps. | 10 all-star groups, 9 pool teams, 20 weekly prize history items, 22 recap index items and 23 archive files. Mostly names, dates, weeks and links. | Home, contest pages, records, recaps, awards. Contest edition/entries and prize ledger only after data and visibility review. Keep published articles as static content. |
| `src/pages/mlb-top-100/players-data.js` | Curated MLB prospect list, static; includes ETA years. | Top 100 names and prospect attributes; identity/ownership links use a separate name-based map. | MLB Top 100 and roster context. Candidate prospect ranking edition; verify provider edition and IDs before ingestion. |
| Live category leaders via Home category leader helpers | Browser requests MLB Stats API season leader splits; current season, request-time refresh. | MLB IDs and category values; a bounded leaderboard slice, not a historical dataset. | Home leaders. Use repository-backed facts only after category/qualification parity; retain stat rules and league ownership context. |
| `data/trending-players.js` | ESPN add/drop and league-default feeds with MLB identity/stats enrichment, daily. | 80 trending and 80 available rows keyed by names/positions; thresholds and ownership are snapshots. | Trending/draft tools. Revalidate provider rights, identity and time semantics before storing as separate source observations. |

## Data model and migration order

Reuse `player` by verified MLB ID. Use `player_asset` and `player_asset_identifier` for fantasy ownership and role-specific Fantrax identifiers. MLB totals reference the real player; an MLB pitching or batting row alone does not create a fantasy asset. Resolve name-only records separately using reviewed evidence, never automatic merges by name. Free agents and historical major leaguers can enter the player table directly by verified MLB ID.

V3 adds one season observation and two typed fact tables. Each observation belongs to MLB Stats API regular-season totals, has collection time, database import time, source provenance and a hash. Facts use integer counts and integer pitching outs. A null is an unavailable field. A valid zero remains zero. The versioned exporter maps MLB fields directly to the corresponding typed columns.

- Batting keeps games played, plate appearances, at-bats, hits, runs, home runs, RBI, steals, caught stealing, total bases, strikeouts and walks.
- Pitching keeps games pitched/started, opponent at-bats and hits, earned runs, wins, losses, quality starts, saves, blown saves, strikeouts, walks and outs. MLB's innings notation is converted exactly, so `1.1` means four outs. Quality starts come from the season advanced split when present. The raw exporter leaves an unavailable figure null even where the legacy weighted model imputes zero.
- Rate and advanced metrics outside these fields remain with the source. Compute derived metrics only when the appropriate numerator, denominator, and methodology are available.

Full revisions publish atomically. The last accepted observation for a season supplies reads. The previous revision remains queryable in PostgreSQL. Future dated stats should use separate game/date facts keyed by source game ID and player, with explicit aggregation policy.

Next, validate standings/week/matchup/category source parity before adding league facts. Then migrate provider ranking editions and ranked assets, followed by valuations and deterministic score runs with method versions and input observations. Keep paid/derived/league-specific data distinct from official MLB facts. Proposed joins are source → edition → player or asset fact, league → season → season team → period/matchup, and method version → evaluation run → score. Scope subsequent Flyway migrations to each verified source.

## Synchronization and API

V3 uses the non-web local CLI and the existing PostgreSQL identity-write advisory lock with an independent statistics transaction. The season observation receipt is the last published revision. A future scheduled run ledger should also record successful unchanged checks and failed attempts. Dry runs roll back facts and identity enrichment. Preserve the existing Railway roster worker. After approval, use one bounded non-web runner for low-frequency dataset commands with separate clocks, timeout budgets, retry/backoff, authenticated logs, run receipts and per-dataset transactions. A stats failure must leave rosters and successful stats untouched. Keep private JDBC and operator-controlled manual execution. Do not share provider keys with the browser or add write endpoints.

The read API is `GET /api/v1/player-stats/batting?season=2026&mlbId=660271&page=0&size=1` and the equivalent `pitching` path. Requests require an MLB season from 2000 through the current UTC year and accept page sizes from 1 to 100. Public requests also require a positive MLB ID. Responses include the source and timestamp of the latest season observation. An unavailable season returns an empty page with a null observation. A player without a record in an observed season returns an empty page with the season's observation.

Phase 6A uses both endpoints in Team Player Details for MLB seasons 2023–2026, independently of the fantasy roster season. After rollout approval, set `PUBLIC_PLAYER_STATS_ENABLED=true` on the Railway API before publishing the updated frontend. The flag defaults to false and enables GET and HEAD on the two exact paths under the existing CORS policy. Clear the flag to close both paths. Import commands remain in the operator CLI. MLB leaders and Trade Analyzer are candidates for later migration after side-by-side parity checks.

Phase 6C adds an independently gated Home category-leader read API using V4 observations. The existing version 1 exports, season totals and Player Details reads remain compatible. Version 2 adds nullable provider counting statistics and source rates, observed display clubs, and role-specific club memberships. League-wide totals retain one row per player and role. The Home adapter can fall back to the whole legacy MLB feed while the candidate is evaluated. See [the Phase 6C plan](PHASE-6C-PLAN.md) for the source gaps, fantasy ownership rules and verification.

Keep repository queries behind Java services with typed DTOs. Future Spring AI tools may call deterministic roster analysis, player comparisons, rankings/valuation history, trade evaluation, free-agent and franchise-history services. Expose source dates and model versions with calculated results. No AI provider, keys, embeddings or vector database are needed now.

## Rollout, cost and limits

Start with a private backup, integration test on disposable PostgreSQL, and dry-run per season. Confirm raw totals and Ohtani's two stat groups against MLB. After approval, apply V3 and import reviewed seasons before publishing new routes or changing consumers. Pause new imports on failure, keep prior successful revisions, and use a V3-compatible application build for rollback. Prefer corrective snapshots over deleting rows or downgrading Flyway. Existing worker images need Flyway forward-compatibility verification before any shared production V3 activation.

The disposable three-season load measured about 1.25 MiB for the three V3 relations including indexes, plus 1.03 MiB for the shared player relation including its preexisting roster players. Budget about 1–3 MB for a comparable initial load. One 0.3–1 MB current-season revision per week could add roughly 15–52 MB per year plus backup/WAL overhead. At published $0.15/GB-month volume pricing, 52 MB adds roughly $0.008/month of volume metering. Phase 5A adds no Railway service or scheduled compute. Measure relation sizes and worker usage before setting retention. [Railway pricing](https://docs.railway.com/pricing/plans)

Coverage is MLB regular-season total rows only. No minor league, postseason, daily lines, historical source corrections timestamp, or ranking migrations are inferred. Collection time describes the fetch, not MLB's original publication time. Verify counts and availability for each season before activating.


## Local exercises

From the frontend checkout with Node 24 or later, export a complete season to a temporary file.

```powershell
$phase5Export = Join-Path $env:TEMP 'uti-2026-mlb-season.json'
node scripts/player-values/update-mlb-stat-values.mjs --export-season 2026 $phase5Export
npm.cmd test
npm.cmd run build
```

From the backend checkout, use Java 21 and set `DB_URL`, `DB_USER`, and `DB_PASSWORD` for a **disposable local** database. For the integration suite set `PHASE1_TEST_DB_URL`, `PHASE1_TEST_DB_USER`, and `PHASE1_TEST_DB_PASSWORD` as needed. The test creates a fresh schema. A dry run rolls back import work after startup; startup can apply migrations.

```powershell
.\mvnw.cmd -B -ntp clean verify
$phase5Export = Join-Path $env:TEMP 'uti-2026-mlb-season.json'
$phase5Jar = 'target/fantasybaseball-0.0.1-SNAPSHOT.jar'
java -jar $phase5Jar import-mlb-stats $phase5Export --dry-run
java -jar $phase5Jar import-mlb-stats $phase5Export --apply
java -jar $phase5Jar import-mlb-stats $phase5Export --apply
```

The second apply should return `UNCHANGED` with the same observation UUID. Start the API with the default profile against the test database and query batting and pitching with the example URL above. The production route allowlist excludes these paths by default.

**Suggested Phase 5B.** Rehearse the V2-to-V3 upgrade and roster-worker compatibility in staging using a restored copy, then approve a bounded raw-stat backfill and compare the official inputs used by Home leaders and the trade model. Make the first consumer switch only after parity is demonstrated.


## Phase 5B deployment preparation

The local rehearsal verified the upgrade from a populated V2 schema, a successful roster sync by the updated worker and all three MLB imports without changing roster asset UUIDs or Fantrax identifiers. The older worker accepted the V3 schema with a Flyway warning and completed a dry run under existing validation settings. See [PHASE-5-DEPLOYMENT.md](PHASE-5-DEPLOYMENT.md) for the verified Home comparison, future consumer boundary, and rollout sequence.
