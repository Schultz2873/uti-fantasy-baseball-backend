# UTI Fantasy Baseball backend implementation roadmap

## Phase 6F - Trade Analyzer local preview

6F.1 and 6F.2 use one validated V5 snapshot across ten teams. The local Angular tradeRoster flag enables UUID selection and the simplified builder. Static and production configurations keep the preview off. A failed or inconsistent load uses a dated whole-roster fallback. No migration, historical endpoint, provider call or production change.

The December 16 restore confirmed 397 assets, 335 dynasty ratings and 346 Performance scores. The preview grades full market packages A+ through F, suppresses incomplete verdicts and isolates explicitly confirmed drop costs in detailed analysis. The 30-scenario study and ranking review are in frontend docs/phase-6f. Individual pricing stays unchanged and the nonlinear proposal remains offline. Keep 6F.3 pending and 6E.5 independently pinned at 2d4d0c81b97b444fd6c2ecd646ba0104ddec5d1c.

See the [Phase 6F plan](PHASE-6F-PLAN.md). Use V5 roster snapshots, role-specific fantasy assets and stored MLB observations. Propose a bounded read-only history GET for two teams with snapshot validation, batched season totals and revision-aware caching. Keep hypothetical swaps and arithmetic local. No new schema or provider access is needed for the first release. Compare 2023-2026 across the 12 published categories using pooled denominators. Keep historical results separate from future projections, dynasty estimates and optional Spring AI commentary.

Phase 6E.5 remains on hold. This design is independent of its pinned runtime and release gates.

## Phase 6E.5 candidate - December 17, 2026 UTC

Hold release pending a successful automatic V5 Fantrax run, live 2026 schedule verification after provider throttling, a fresh restore-verified backup and explicit approval. The supervised production apply passed. Retain V5 worker `46e89bc78fc0ed818299383a1f23394ee384d1c2`, roster exporter `12781d1f07dc17fa4f77d6be8b8bef405ad3f237`, runtime `FANTRAX_API_KEY`, `--apply` and `45 13 * * *` UTC. Keep roster and weekly season mappings separate.

Backend candidate `2d4d0c81b97b444fd6c2ecd646ba0104ddec5d1c` includes authenticated scoring periods. Linux rehearsal preserved all existing tables through V6. The 585-game 2026 reconciliation completed with UNCHANGED and zero database differences. It used STORED after a Fantrax rate-limit warning and peaked at 656.7 MiB under 1 GiB. The 2027 schedule came directly from FANTRAX. V5 roster import and stored API routes passed on V6.

After approval use [the Phase 6E.5 production runbook](PHASE-6E-PLAN.md#phase-6e5-production-deployment-runbook) for exact variables, grants, commissioning and rollback. Deploy the API first with the three existing public flags true and both live options false. Then commission the private MLB worker with exporter `ea991a6590cccac9dc327ba01034d8eab799318c` and its own runtime Fantrax secret. Verify dry run, apply and replay before scheduling. Keep Angular on stored data with both live flags off. No credentials belong in the browser build. GitHub Actions roster and results jobs require their own runtime secret.

**Status** — Phase 2A approved and the 2027 roster snapshot validated locally. Phase 2B connects the local Angular Team lineup to the versioned read API. GitHub Pages builds use the static snapshot. Phase 3 prepares Railway production deployment before automated Fantrax synchronization.

## Workspace audit

At the start of the audit, the standalone API had a Spring Boot entry point, a context-loading test and `GET /api/health`. The health controller returns a constant response. Git reports `uti-fantasy-baseball-backend` and `uti-fantasy-recap` as separate repository roots. The sibling frontend checkout was inspected at `854a8f18` with a modified README and an untracked `backend/` scaffold. That scaffold has its own database configuration, Docker Compose and a Flyway V1 that creates a minimal `draft_session` table. Confirm its role before draft integration and keep its migration history separate from the standalone API history.

The Angular frontend is a static multipage build. `scripts/build/build-site.mjs` reads page-specific HTML documents, generates page bootstraps and assembles the site alongside the archive. `src/main.ts` loads legacy data scripts before or after Angular component startup according to each page's build configuration. `angular.json` copies the root `data/` tree and static assets. Consumers use browser globals, ES modules, CSV fallback or direct MLB Stats API requests. An Angular data adapter can replace a source without changing routes, DOM or styles.

| Feature | Current models, data services and dependencies |
| --- | --- |
| Team lineup and team pages | `team-lineup-data.ts` consumes `UTI_ROSTERS` from `data/rosters.js`. A roster tuple is slot, status, name, MLB team, position, optional MLB ID. Lineup visuals also use Show ratings. `team-history.ts` and `team-cornerstone-data.ts` use history, ownership, values and cornerstone data. Team names currently join several datasets and feed links and logos. |
| Home dashboard and ticker | `home-dashboard-data.ts` maps weekly rows, matchup summaries, standings, draft order, prize money and recaps. `site-header.ts` loads weekly stats, fantasy owners and player values for ticker features. `category-leaders-data.ts` uses roster ownership and MLB season stats. Trending scripts use static trending snapshots. |
| Trade analyzer | `trade-analyzer-data.ts` defines the UI player projection and loads `data/players.js`, current rosters and Fantrax actual scores. `trade-rosters.mjs` reconciles ownership with current rosters via names and aliases and makes unmatched roster assets available as unrated. Trade state and the package/tier calculations are client-side. Preserve free agents, prospect outlook, draft assets, separate dynasty and performance views, and null valuations. |
| Player rankings and values | `data/players.js` combines curated player IDs and aliases with FantraxHQ, FantasyPros, MLB stat snapshots and valuation logic. `data/player-values.js` serves shared views. `mlb-top-100-data.ts` projects prospect data from `players-data.js` and joins ownership and team logos. `data/fantasy-owners.js` is a legacy name-based map. Preserve its behavior until each consumer can use season-specific roster ownership with parity. |
| Standings and history | `league-history-service.ts` loads current `WeeklyRow` data and Yahoo 2023–2025 snapshots. `league-analytics.ts` supports CSV and computes matchup/standings metrics. `league-history.ts`, Intelligence, Team History and Record Book use season metadata, scoring rules, completed results, playoff data and all-star selections. Preserve separate regular season and playoffs, historical names and seasons with summary-only evidence. |
| Draft Night | `draft-session.ts` models events, picks/passes, phases, setup, clock and totals. `DraftNightState` uses draft order, team logos, roster tuples and FantraxHQ ranking data. It stores the session as JSON under `uti-draft-night-${season}-v1`, syncs tabs with the storage event and can restore a backup. |
| Robot Locker and achievements | `RobotLockerState` reads rosters, weekly stats and season results. `robot-rewards.ts` computes unlocks with eligibility and completed-week checks. `uti-robot-locker-v1` stores equipped looks keyed by team. Catalog, artwork and reward logic are client-side. Browser data is only available from the origin and device that saved it. |
| Other pages | Home Run Pool uses `data/homerun-pool.js`, logos and MLB stats. Recaps use `data/recaps.js` and static archive HTML. Prize amounts and league contract content can remain published assets during the core migration. |

The only application `localStorage` consumers found under `src/` are Draft Night and Robot Locker. Current trade analyzer state is in memory. The roster fixture contains both `Shohei Ohtani-P` (SP) and `Shohei Ohtani-H` (DH), each with MLB ID `660271`. The Yahoo 2023 CSV retains the canonical and original team and opponent names and includes `BSV`, `SVH` and tiebreak fields. The current Fantrax CSV represents saves with `NS` and has its own regular-season and round fields. The archive import must preserve these source-specific fields.

## Where PostgreSQL provides value

| Priority | Data | Benefit |
| --- | --- | --- |
| First | Leagues, seasons, teams, players, assets and roster observations | One season-aware source of ownership for lineups, trade analysis, category leaders and draft setup. Stable IDs support renames, split player roles and as-of roster queries. |
| Next | Weekly matchups, standings inputs and historical results | One replayable record for standings, the record book, Intelligence and achievement calculations, with publisher-specific scoring evidence retained. |
| Later | Rankings, values and actual player scores | Dated snapshots allow comparisons across seasons and show which source and methodology produced a value. |
| After authentication | Draft sessions and Robot Locker outfits | Shared draft state across devices, concurrency control for commissioner actions, and persistent equipment preferences associated with an authorized owner. |

Keep recap HTML, artwork, styles, and league contract content as static site assets while these data sources migrate.

## Import pipeline inventory

| Workflow or command | Existing contract |
| --- | --- |
| `update-team-pages.yml` | Runs `update-rosters.js` and `update-show-ratings.js`, then commits `rosters.js` and `show-ratings.js`. The roster script uses Fantrax roster and player endpoints and an MLB name/alias lookup for headshot IDs. It has Fantrax item IDs available before serialization. Published tuples omit those IDs and use team names as keys. P/H suffixes are removed for MLB matching while the display row can retain the role. |
| `import-fantrax.yml` | Runs the weekly converter test and `import-fantrax.js`. `fantrax-weekly.js` uses league schedule, matchup scores and standings, then the importer merges completed rows and publishes CSV and JS plus relevant HTML updates. Keep this schedule and output contract. |
| `import-fantrax-player-scores.mjs` | Manual season-tagged hitter/pitcher CSV import for actual performance. Preserve separate source roles and keep observed scoring distinct from dynasty estimates. |
| Rankings, stat values and trending workflows | `update-fantasypros.yml`, `update-fantraxhq.yml`, `update-mlb-stat-values.yml` and `update-trending-players.yml` refresh their own snapshots and shared player values. Preserve source and dates, existing credentials and generated paths. |
| `deploy-pages.yml` | Builds the Angular output and publishes Pages. Keep the existing scheduled-refresh-to-deploy path independent of API availability. |

`scripts/fantrax/fantrax-config.js` deliberately has separate roster and stats league selections for offseason rollover. Fantrax issues new league identifiers across seasons. Require explicit season metadata in database import artifacts. Current standings, current draft and current rosters can refer to different seasons.

## Phase 1 implementation and local operation

Use the [Phase 2A local initialization runbook](LOCAL-DATABASE.md) for the existing PostgreSQL database. It includes a schema preflight, exact PowerShell commands, and read-only pgAdmin verification queries.

The API uses JPA for its read model and Spring JDBC for the import transaction and source-ID lookups. Flyway V1 creates `league`, `season`, `team` (franchise), `season_team`, `season_team_alias`, `player`, `player_asset`, `player_asset_identifier`, `roster_snapshot`, `roster_snapshot_team` and `roster_entry`. Snapshot team coverage records the source team name and distinguishes a confirmed empty roster from a team missing from an older observation. Entries use UUID primary keys with unique snapshot/asset and unique snapshot/team/display-order constraints. The published file contains a date only, so observations use `observed_on` and corrections with the same date are ordered by import time. Flyway V1 is additive and expects an empty target schema or an existing Flyway history. Review an unexpected nonempty schema before running a migration.

From the backend checkout, use a Java 21 JDK and supply `DB_PASSWORD` in the shell. Optional `DB_URL` and `DB_USER` override the local defaults documented in [AGENTS.md](AGENTS.md).

```powershell
.\mvnw.cmd verify
.\mvnw.cmd spring-boot:run
Invoke-RestMethod http://localhost:8080/actuator/health/database
```

Run the last command in a separate terminal. The original `/api/health` route remains available. Actuator also exposes aggregate `/actuator/health`. Its database health group queries PostgreSQL and returns health status with details hidden.

To run automated PostgreSQL integration coverage, set `PHASE1_TEST_DB_URL` and `PHASE1_TEST_DB_USER` to a disposable database and an account that can create schemas. Supply `PHASE1_TEST_DB_PASSWORD` if required. Run `.\mvnw.cmd verify`. The test creates a uniquely named schema, runs Flyway and Hibernate validation, then exercises relational constraints, atomic rollback, duplicate imports, season isolation, historical reads, player roles and JSON responses. Without the test database environment, the integration test is skipped and input validation tests still run. Retire the disposable database after testing.

### Local roster import

```powershell
$rosters = '..\uti-fantasy-recap\data\rosters.js'
$manifest = 'imports\uti-2027-roster-manifest.json'
$apiJar = 'target\fantasybaseball-0.0.1-SNAPSHOT.jar'
java -jar $apiJar import-rosters $rosters $manifest --dry-run
java -jar $apiJar import-rosters $rosters $manifest --apply
```

The supplied manifest is for the 2026-11-13 observation of the 2027 Fantrax roster league. Its season mapping comes from the frontend Fantrax configuration. For a different export, verify the season, expected team membership and per-team entry counts against a complete upstream source before adapting the manifest. Keep franchise slugs stable across renames. Add verified Fantrax team IDs as `fantraxTeamId` on team mappings and verified Fantrax asset IDs in `fantraxPlayerIds`, keyed by exact `Team Name/Player Name` from the artifact. A suffix such as `-P` or `-H` is part of that key.

Dry run parses the generated JavaScript assignment as JSON, checks completeness and duplicate identities in the artifact, and reports unresolved names and missing Fantrax ID counts without starting Spring or connecting to PostgreSQL. Apply also checks database identity conflicts, checks that every known season team is covered, and rolls back the full snapshot on failure. Identical retries report `UNCHANGED`. The supplied static file has MLB IDs and can import with empty Fantrax team and player IDs. A row with neither identity is reported and must be resolved before apply. Existing Fantrax-only players can receive verified MLB IDs on a later import. A provisional identity that conflicts with an already linked MLB player requires manual reconciliation.

### Implemented read API

| Route | Parameters and behavior |
| --- | --- |
| `GET /api/v1/leagues` | Lists leagues by slug. |
| `GET /api/v1/seasons` | Optional `league` slug and `season` year. |
| `GET /api/v1/teams` | Required `season` year and optional `league` slug. Returns season-team and franchise UUIDs. |
| `GET /api/v1/players` | Optional `query`, zero-based `page` and `size` from 1 to 200. Returns each player's known role-specific assets. |
| `GET /api/v1/teams/{teamId}/roster` | Use the season-team UUID from the teams route. Optional `season` validates the selected team and `asOf` selects the latest observation on or before a calendar date. Returns a 404 for an unknown team or unavailable observation. |

## Architecture for subsequent stages

A single deployable Spring Boot service under `com.uti.fantasybaseball` with packages `league`, `season`, `team`, `player`, `roster` and `importing`. Place player assets with player identity. Each feature owns its DTOs, controller, service, repository and entities as applicable. Map DTOs inside a read transaction and use targeted queries or projections for roster reads. Use constructor injection, Bean Validation and consistent problem responses. Keep the existing health route.

Serve versioned JSON under `/api/v1`. Scope league resources by league slug and year. Use internal UUIDs for stable cross-references, preserve legacy slugs/names in adapters and expose source IDs where clients require them. GitHub Pages remains the frontend host. A separately hosted HTTPS API and restricted CORS origins for the production site and local development are required before frontend cutover. API base URLs may be public config. Start with published read data and an operator-run importer. Add league-scoped membership and authenticated commissioner permissions before shared writes. Audit the actor and changes on future commands.

## Relational model and planned extensions

All entity IDs are UUID primary keys unless a composite key is shown. Provider identifiers are text to preserve their exact representation. Use `date` for calendar dates and `timestamptz` for import and observation times. Keep history with restrictive foreign keys and use explicit archival operations.

| Table | Columns and constraints |
| --- | --- |
| `league` | `id, slug, display_name`. Unique slug. |
| `season` | `id, league_id, year, status, source_system, source_league_id`. Unique league/year. Unique provider/league ID where supplied. Allow Yahoo or manually curated seasons with missing IDs. |
| `team` | `id, league_id, slug`. Unique league/slug. Represents franchise continuity confirmed by league records. |
| `season_team` | `id, league_id, season_id, team_id, display_name, legacy_slug, source_team_id`. Unique season/team and season/source team ID where known. Composite foreign keys ensure both parent rows belong to the same league. Historical names live here. |
| `season_team_alias` | `season_team_id, source_system, alias` as composite key. Use a curated per-season mapping and report alias collisions during import. |
| `player` | `id, display_name, birth_date, mlb_id`. Nullable MLB ID, unique when present. Verified MLB identity can connect multiple provider assets. |
| `player_asset` | `id, player_id, role`. Role constrained to hitter or pitcher, unique person/role for the initial league. Preserve two assets for Ohtani even if both have the same MLB ID. |
| `player_asset_identifier` | `asset_id, source_system, external_id`. Unique source/external ID for confirmed asset-granular feeds. Store Fantrax asset IDs and existing frontend IDs here. Person-granular or unverified IDs stay in source observations until resolved. |
| `roster_snapshot` | `id, season_id, source_system, observed_on, imported_at, content_hash, source_reference`. Unique season/source/observation date/content hash. Each row describes a validated complete observation. |
| `roster_snapshot_team` | `snapshot_id, season_id, season_team_id, source_team_name`. Primary key snapshot/team and composite foreign keys enforce matching snapshot and team seasons. |
| `roster_entry` | `id, snapshot_id, season_team_id, asset_id, slot, status, source_name, mlb_team, position, display_order`. Foreign keys require snapshot coverage and a known asset. Unique snapshot/asset and snapshot/team/display order. One fantasy owner per asset per observation, while hitter and pitcher assets may be on different teams. |

Select the latest accepted snapshot by observed time. Index season/observation time for current and as-of queries and define stable ordering for corrections. A backup dated only to a day should retain its original date precision in source metadata. Report missing roster history explicitly. Preserve unmatched roster names in staging and report them for review. Allow a provisional asset when a stable upstream identifier and role are available even if MLB identity is missing. Track source payloads and reconciliation reports independently of the published read model. Keep display order and status distinctions such as ACTIVE, RESERVE, INJURED_RESERVE and MINORS. Treat eligible positions, roster slot and asset role as different concepts.

## Candidate API expansions

| Request | Response |
| --- | --- |
| `GET /api/v1/leagues` | Public league identifiers and display names. |
| `GET /api/v1/leagues/{slug}/seasons` | Available years, source context and season status. |
| `GET /api/v1/leagues/{slug}/seasons/{year}/teams` | Season team DTOs with franchise ID, season team ID, display name and legacy slug. |
| `GET /api/v1/players?query=...&page=...` | Stable paginated player lookup with asset roles and verified IDs. Bound page size and define ordering. |
| `GET /api/v1/leagues/{slug}/seasons/{year}/rosters?asOf=...` | One roster observation for all teams with source and observation date, optionally on or before a requested date. |
| `GET /api/v1/leagues/{slug}/seasons/{year}/teams/{teamSlug}/roster?asOf=...` | Same observation and entry projection scoped to one team, suitable for the lineup. |

Each roster entry includes player ID, asset ID, asset role, source IDs when known and the fields needed to reconstruct the tuple in an Angular adapter. Use `400` for invalid input and `404` for an unknown resource or missing observation, distinguishable by problem type. A known team with a confirmed empty roster returns an empty list. Use ETags for published snapshots once deployed.

## Delivery stages and acceptance checks

1. **Schema and local read API delivered in Phase 1.** Flyway V1 and Hibernate validation run at startup. PostgreSQL integration coverage exercises unknown resources, season scoping and database constraints.
2. **Local roster import delivered in Phase 1.** The import has explicit crosswalks, role-aware IDs, validated coverage, transactional publication, source checksums and duplicate protection. The initial artifact is the published 2027 roster snapshot. Enrich it with verified Fantrax IDs and add historical observations as independently verified source files become available.
3. **Railway deployment before Fantrax automation.** Follow [RAILWAY-DEPLOYMENT.md](RAILWAY-DEPLOYMENT.md) to provision private PostgreSQL, deploy the Java 21 API, import the reviewed 2027 snapshot, verify access, and rehearse rollback. Keep the frontend on static data until the hosted API passes verification. Schedule automated Fantrax synchronization only after the Railway deployment and backup/restore checks pass.
4. **Expand the roster read pilot.** Introduce a frontend adapter with a reversible build/runtime switch and begin with the team lineup. Compare counts, order, names, imagery, slots and statuses against the published snapshot. Use existing static data as fallback for network failure or unavailable data, preserving its source date. Roll back by turning off API reads. Move Trade Analyzer, Category Leaders, Draft Night inputs, Robot Locker roster inputs and other ownership consumers only after each shows parity, including free agents and two-way assets. Leave published imports and Pages deploys operational throughout.
5. **Standings and archives.** Import current Fantrax weekly and playoff rows, Yahoo 2023–2025 data, season summaries, and all-star selections according to source coverage. Preserve raw records, scoring rules, edition-specific team names and corrections. Compare record book, playoff views, category standings, title odds and achievement inputs year by year with current frontend calculations before switching services. Keep static recap HTML and public URLs.
6. **Rankings and performance.** Store versioned provider snapshots and calculated values by asset, season or as-of date and methodology. Reuse existing import outputs and scoring logic until parity is demonstrated. Check ranking ties, provisional ratings, performance versus dynasty, order and source attribution. Move the static snapshot consumers independently.
7. **Authenticated browser state.** Add users and league/team membership with commissioner and member permissions. Draft migration must preserve backup validation, order, events, totals, active/minor/auction constraints and server clock deadlines. Assess any surviving real draft records before planning a transfer. Use transactional commands and version checks for concurrent drafts, then migrate browser backups through an explicit authenticated restore flow. For Robot Locker, agree on team-shared versus personal outfits before introducing a write API. Revalidate equipment and achievement eligibility against backend history and let signed-in owners review and import existing local saved looks. Keep the source browser copy until successful verification. Exercise concurrent updates, unauthorized writes, cross-team isolation and retries.

## Next review

The frontend roadmap in the sibling checkout documents both startup commands, the local same-origin proxy, and the source switch. The Team lineup reads league, season, team and roster data through the existing versioned endpoints. An all-team roster endpoint and the hosted frontend cutover remain candidates for later review. Reserve decisions about ownership of shared state for the authenticated state phase.

Keep Spring AI optional on the long-term roadmap. Use an opt-in profile and server-side Railway Variables for provider credentials. Future AI tools should call the existing league, roster, player, and statistical read services so they share the same business rules.

## Phase 4 · Automated roster synchronization

The production Team lineup uses Railway. The scheduled Fantrax roster worker and its rollout are documented in [FANTRAX-SYNC.md](FANTRAX-SYNC.md). Keep the legacy standings and static roster exports independent. Validate the import in dry-run mode before enabling writes.

## Phase 5A · MLB statistics foundation

See [PHASE-5-DATA-ARCHITECTURE.md](PHASE-5-DATA-ARCHITECTURE.md) for the source inventory, additive V3 and local MLB season totals pilot. Phase 5B begins with staging and parity checks. Keep roster synchronization, public routes and frontend consumers stable pending approval.


## Phase 5B · Coordinated deployment rehearsal

The local V2-to-V3 rehearsal passed with the API and updated roster worker sharing the migrated database. [PHASE-5-DEPLOYMENT.md](PHASE-5-DEPLOYMENT.md) records the exact rollout and verified consumer comparison. The first recommended consumer is a read-only season totals panel in Team lineup Player details. Home leaders and trade calculations retain their existing sources pending parity and approval.

## Phase 6A · Team Player Details MLB totals

Implemented and verified locally against the restored post-V3 PostgreSQL 18.7 database. Team Player Details requests batting and pitching by MLB ID for 2023–2026, defaults to 2026, and keeps the 2027 fantasy lineup and The Show ratings independent. The API reads the latest MLB season observation and preserves null fields. The production routes default to disabled. The 2022 fantasy season remains standings-only.

See [PHASE-6-PLAN.md](PHASE-6-PLAN.md) for the verification results and approved-release sequence. Activate and verify the backend before allowing the frontend change onto `main`. Home leaders, trade inputs, prospects, historical standings, and Fantrax sync continue to use their existing sources.

## Phase 6C · PostgreSQL Home MLB leaders

See [PHASE-6C-PLAN.md](PHASE-6C-PLAN.md) for the category contract, V4 backfill, and parity checks. The production API is enabled and the prepared Angular release uses it for Home leaders, with the whole legacy feed available as fallback. The December 13 parity check matched all four production observations and verified ownership against the current 2027 roster. The Angular release awaits publication. The weighted Trade Analyzer feed stays on its existing collector path.

## Phase 6D · Fantasy-week MLB leaders

Phase 6D is published. V5 and both weekly API routes are live in Railway, Fantrax synchronization is restored, and the post-V5 backup was restoration-tested. The production audit matched all 288 weekly cards and 812 leader entries for the 24 verified 2026 periods. Current role-specific ownership matched the December 13, 2026 snapshot. GitHub Pages serves the final desktop and mobile MLB Leaders layouts. The 26 provisional 2027 periods have no game totals, 2023–2025 remain Full Season only, and 2022 remains standings-only. See [PHASE-6D-PLAN.md](PHASE-6D-PLAN.md) for the audit and rollout.

## Phase 6E · Automatic MLB statistics synchronization

Phase 6E adopts a hybrid design. Phase 6E.1 adds the independent finalized-data worker and V6 schema. Phase 6E.2 adds the default-off current-season read-through pilot. Both are checkpointed. Phase 6E.3 is implemented locally with a separate default-off flag. It overlays active-week box scores on published game facts, uses the same ranking SQL as the worker and switches to the published contribution when a game is synchronized. Historical weeks stay on PostgreSQL and the Home freshness control distinguishes provisional, finalized and stale results. See [PHASE-6E-PLAN.md](PHASE-6E-PLAN.md) for measurements and activation gates.

The Phase 6E.3 checkpoint is on backend `master` and frontend `redesign`. V6 preserved all restored V5 data, and the deployed Fantrax worker and V5 API fallback passed against V6. The independent MLB worker passed repeatable corrections and partial-failure recovery on the isolated clone. Each on-demand feature has a separate regular-season verification gate.

Phase 6E.4 passed on December 16, 2026. Linux AMD64 containers verified the V6 migration on a restored PostgreSQL 18.7 backup, the pinned V5 Fantrax worker and the restricted MLB worker on fixtures. The reconciliation dry run peaked at 360.5 MiB under a 1 GiB limit. All 20 backend tests and 94 frontend tests passed separately. The current release gates are at the top of this roadmap. Follow the backend PHASE-6E-PLAN.md runbook. Keep published reads enabled and both live pilots disabled.
