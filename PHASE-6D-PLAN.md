# Phase 6D · Fantasy-week MLB category leaders

## Scope and data sources

The Home cards compare official MLB performance over UTI fantasy scoring periods for informational use. League scoring, standings, awards, payouts and results continue to use their existing sources. Official MLB corrections may change previously published weekly leaders. Ownership is the latest eligible UTI roster snapshot, resolved by MLB ID and hitter or pitcher role. The weekly response includes that snapshot’s date.

| Season | Home coverage | Scoring periods |
| --- | --- | --- |
| 2022 | Standings only | Weekly and season category leaders unavailable |
| 2023–2025 | Full Season | Weekly unavailable until exact Yahoo schedules are recovered |
| 2026 | Fantasy Week and Full Season | 24 verified Fantrax periods. Extended periods 1 and 16. Playoffs 22–24. |
| 2027 | Provisional Fantasy Week schedule | 26 periods at the initial refresh. Extended period 17. Playoffs 24–26. Stats populate as games become final. |

Fantrax league info supplies the scoring period timestamps and playoff start. Store the timestamps in UTC, with the provider’s inclusive end second converted to the exclusive boundary by adding one second. Assign MLB regular-season games by their original official schedule start instant within that interval. A game starting exactly at a cutoff belongs to the next period. Each doubleheader game has its own MLB game ID. Use the completed box score of a suspended game with its original official listing and count it once. Postponed or canceled listings contribute nothing. Use MLB’s official replacement listing when it becomes final.

## Qualification and publication

Use the same 12 category cards and category directions as Full Season. Net stolen bases is SB minus CS. The card labeled SV+H uses saves plus holds minus blown saves. AVG and BAA use hits divided by at-bats. ERA uses earned runs × 27 divided by pitching outs. WHIP uses (walks + hits) × 3 divided by pitching outs. Preserve missing inputs and require a positive denominator. Ties at displayed precision are ordered by MLB ID.

For a period with *G* completed MLB games, hitters qualify for AVG at `max(5, ceil(10 × G / 90))` at-bats. Pitchers qualify for ERA, WHIP and BAA at `max(9, ceil(15 × G / 90))` outs. Ninety completed MLB games represent a six-game slate per club. The minimums are published in the schedule and can rise while a period is in progress.

V5 adds five tables for revision metadata, scoring windows, MLB games, per-game player-role-club facts and precomputed leaders. MLB ID links to the existing player table. Imports can add an MLB-only player when needed. They do not rewrite existing players or create fantasy assets. A single database transaction validates the input, loads the complete season export and materializes winners before the latest revision becomes visible. Exact replays are idempotent. Older observations and incomplete exports missing previously imported games are rejected. The latest raw game facts and historical leaderboard revisions are retained.

## Local workflow

Use an isolated PostgreSQL database restored from V4. Set `DB_URL`, `DB_USER` and `DB_PASSWORD` for that database before starting the jar. This rehearsal used local PostgreSQL 18.7 at `127.0.0.1:55462`, database `uti_phase6d_dev`. Build with Java 21 and `.\mvnw.cmd verify`.

```powershell
New-Item -ItemType Directory -Force target/phase6d
node scripts/export-mlb-fantasy-periods.mjs 2026 6cjtuqcvmicf87yd target/phase6d/2026.json
node scripts/export-mlb-fantasy-periods.mjs 2027 oiz2eqh6mvnrbhzy target/phase6d/2027.json --schedule-only
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar import-mlb-periods target/phase6d/2026.json --dry-run
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar import-mlb-periods target/phase6d/2026.json --apply
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar import-mlb-periods target/phase6d/2027.json --dry-run
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar import-mlb-periods target/phase6d/2027.json --apply
```

Flyway runs at CLI startup, including on a dry run. The dry-run transaction rolls back the imported rows. Repeat the 2027 schedule-only command for a schedule refresh before games are imported. After MLB games are available, omit `--schedule-only` and refresh the full season export. Fresh pulls retrieve the latest official box scores. Use `--resume` with a dedicated output location only to resume an interrupted collection using its cached box scores.

`PUBLIC_FANTASY_PERIOD_LEADERS_ENABLED` defaults to false in the production profile and allows GET and HEAD for two exact routes independently of the existing season and player statistics flags.

- `/api/v1/fantasy-periods?season=2026`
- `/api/v1/fantasy-period-leaders?season=2026&period=1`

The local Angular API config enables `fantasyPeriodLeaders`. The production Angular config leaves it off until rollout. Home reuses the existing cards, offers a season selector and week controls, selects an active verified window when available and otherwise starts in Full Season. A weekly error or empty week leaves weekly statistics unavailable. The existing whole-feed legacy fallback applies to Full Season.

## Rehearsal results and release preparation

- 2026 loaded 2,339 unique games and 69,778 game facts covering all 24 windows. Local HTTP returned 288 populated cards and 812 leader entries. Confirmed the April 6 cutoff at 20:10 UTC and verified normal, extended and playoff windows.
- 2027 loaded 26 provisional windows with zero games. The 2026 dry run and apply succeeded, and replay returned `UNCHANGED`.
- V5 tables and indexes used 24,657,920 bytes (23.52 MiB). The full import rehearsal, including Java startup, took under 10 seconds per run. The replay took 4.6 seconds. The 24 warm sequential loopback requests averaged 5.6 ms, with a range of 4.1–8.2 ms. These measurements describe this local machine.
- The V4 source restore and V5 rehearsal matched on fingerprints for the 397 fantasy assets and identifiers, 5 local roster snapshots and 1,985 entries, roster-linked player records, and all 8 season observations, 6,054 batting totals and 6,918 pitching totals and associated club rows.
- Backend Maven verification passed all 14 tests. The exporter test passed. Angular passed all 92 tests, the production build and the local API build.

For a later rollout, verify a fresh V4 backup by restoring it, keep both weekly flags disabled while migrating and backfilling, then verify local-style counts and an HTTP sample against the migrated environment. Enable the backend flag before enabling the frontend flag. Disable the weekly flags if weekly reads need to be withdrawn. V5 is additive and disabling the flags leaves the imported data available for recovery and review.

A recurring worker remains a deployment task. Run one private serialized job to refresh the Fantrax schedule, fetch and validate final MLB game box scores, dry-run the import, then apply and record the revision receipt. Keep the weekly worker independent of Fantrax roster synchronization. Before relying on frequent production refreshes, measure provider traffic and PostgreSQL write and WAL growth. Full-season recomputation was used for this rehearsal. For ongoing operation, consider refreshing recent and corrected box scores with an occasional wider reconciliation. A provider change that removes an already-published game ID requires manual review. The 2027 schedule remains provisional until verified for play.
