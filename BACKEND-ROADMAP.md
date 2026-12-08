# UTI Fantasy Baseball backend implementation roadmap

**Status** — Proposed for approval. Application and database implementation are pending.

## Workspace audit

The standalone API currently has a Spring Boot entry point, a context-loading test and `GET /api/health`. The health controller returns a constant response. Flyway is absent from its Maven configuration and Hibernate currently uses `ddl-auto=update`. The backend directory has no visible Git metadata in this workspace. The sibling frontend checkout was inspected at `854a8f18` with a modified README and an untracked `backend/` scaffold. That scaffold has its own database configuration, Docker Compose and a Flyway V1 that creates a minimal `draft_session` table. Confirm its role before draft integration and keep its migration history separate from the standalone API history.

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

The only application `localStorage` consumers found under `src/` are Draft Night and Robot Locker. Current trade analyzer state is in memory.

## Import pipeline inventory

| Workflow or command | Existing contract |
| --- | --- |
| `update-team-pages.yml` | Runs `update-rosters.js` and `update-show-ratings.js`, then commits `rosters.js` and `show-ratings.js`. The roster script uses Fantrax roster and player endpoints and an MLB name/alias lookup for headshot IDs. It has Fantrax item IDs available before serialization. Published tuples omit those IDs and use team names as keys. P/H suffixes are removed for MLB matching while the display row can retain the role. |
| `import-fantrax.yml` | Runs the weekly converter test and `import-fantrax.js`. `fantrax-weekly.js` uses league schedule, matchup scores and standings, then the importer merges completed rows and publishes CSV and JS plus relevant HTML updates. Keep this schedule and output contract. |
| `import-fantrax-player-scores.mjs` | Manual season-tagged hitter/pitcher CSV import for actual performance. Preserve separate source roles and keep observed scoring distinct from dynasty estimates. |
| Rankings, stat values and trending workflows | `update-fantasypros.yml`, `update-fantraxhq.yml`, `update-mlb-stat-values.yml` and `update-trending-players.yml` refresh their own snapshots and shared player values. Preserve source and dates, existing credentials and generated paths. |
| `deploy-pages.yml` | Builds the Angular output and publishes Pages. Keep the existing scheduled-refresh-to-deploy path independent of API availability. |

`scripts/fantrax/fantrax-config.js` deliberately has separate roster and stats league selections for offseason rollover. Fantrax issues new league identifiers across seasons. Require explicit season metadata in database import artifacts. Current standings, current draft and current rosters can refer to different seasons.

## Proposed backend

A single deployable Spring Boot service under `com.uti.fantasybaseball` with packages `league`, `season`, `team`, `player`, `roster` and `importing`. Place player assets with player identity. Each feature owns its DTOs, controller, service, repository and entities as applicable. Map DTOs inside a read transaction and use targeted queries or projections for roster reads. Use constructor injection, Bean Validation and consistent problem responses. Keep the existing health route.

Serve versioned JSON under `/api/v1`. Scope league resources by league slug and year. Use internal UUIDs for stable cross-references, preserve legacy slugs/names in adapters and expose source IDs where clients require them. GitHub Pages remains the frontend host. A separately hosted HTTPS API and restricted CORS origins for the production site and local development are required before frontend cutover. API base URLs may be public config. Start with published read data and an operator-run importer. Add league-scoped membership and authenticated commissioner permissions before shared writes. Audit the actor and changes on future commands.

## Proposed initial relational schema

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
| `roster_snapshot` | `id, season_id, source_system, observed_at, imported_at, content_hash, source_reference`. Unique season/source/observation time/content hash. Each row describes a validated complete observation. |
| `roster_entry` | `snapshot_id, season_id, season_team_id, asset_id, slot, status, source_name, mlb_team, position, display_order`. Primary key snapshot/asset. Composite foreign keys enforce matching snapshot and team seasons. Index snapshot/team/display order. One fantasy owner per asset per observation, while hitter and pitcher assets may be on different teams. |

Select the latest accepted snapshot by observed time. Index season/observation time for current and as-of queries and define stable ordering for corrections. A backup dated only to a day should retain its original date precision in source metadata. Report missing roster history explicitly. Preserve unmatched roster names in staging and report them for review. Allow a provisional asset when a stable upstream identifier and role are available even if MLB identity is missing. Track source payloads and reconciliation reports independently of the published read model. Keep display order and status distinctions such as ACTIVE, RESERVE, INJURED_RESERVE and MINORS. Treat eligible positions, roster slot and asset role as different concepts.

## Initial API contract

| Request | Response |
| --- | --- |
| `GET /api/v1/leagues` | Public league identifiers and display names. |
| `GET /api/v1/leagues/{slug}/seasons` | Available years, source context and season status. |
| `GET /api/v1/leagues/{slug}/seasons/{year}/teams` | Season team DTOs with franchise ID, season team ID, display name and legacy slug. |
| `GET /api/v1/players?query=...&page=...` | Stable paginated player lookup with asset roles and verified IDs. Bound page size and define ordering. |
| `GET /api/v1/leagues/{slug}/seasons/{year}/rosters?asOf=...` | One roster observation for all teams with source and observation time, optionally at or before an instant. |
| `GET /api/v1/leagues/{slug}/seasons/{year}/teams/{teamSlug}/roster?asOf=...` | Same observation and entry projection scoped to one team, suitable for the lineup. |

Each roster entry includes player ID, asset ID, asset role, source IDs when known and the fields needed to reconstruct the tuple in an Angular adapter. Use `400` for invalid input and `404` for an unknown resource or missing observation, distinguishable by problem type. A known team with a confirmed empty roster returns an empty list. Use ETags for published snapshots once deployed.

## Delivery stages and acceptance checks

1. **Schema and local read API.** Verify the target PostgreSQL schema and privileges. For an empty domain schema, apply standalone Flyway migrations from `src/main/resources/db/migration` using Boot-managed Flyway and PostgreSQL support. If objects already exist, inspect and agree on an explicit reconciliation before applying migrations. Set Hibernate to `validate`. Add feature DTOs, queries, transactions and controllers. Verify migrations on a clean disposable PostgreSQL database and on a repeat startup. Exercise unknown resources, season scoping and database constraints with integration tests.
2. **Identity and roster import.** Pin the source revision and build a league, season, team and alias crosswalk from historical and current sources. Prefer raw stable Fantrax IDs captured in a separate, versioned export or an operator-run capture using the existing fetch contract. Preserve legacy JS artifacts. Use normalized names, birth dates, MLB IDs and explicit roles as matching evidence, and report ambiguities. Import only evidenced roster observations. Keep source checksums and dry-run counts by season, team and status, include unresolved identities, and compare both Ohtani assets. Commit an accepted snapshot and all its entries transactionally. Serialize publication per season/source, make identical retries idempotent, and retain corrections as new observations with deterministic precedence. Reject partial or malformed snapshots and keep last accepted data available.
3. **Roster read pilot.** Deploy a separately hosted API when approved. Introduce a frontend adapter with a reversible build/runtime switch and begin with the team lineup. Compare counts, order, names, imagery, slots and statuses against the published snapshot. Use existing static data as fallback for network failure or unavailable data, preserving its source date. Roll back by turning off API reads. Move Trade Analyzer, Category Leaders, Draft Night inputs, Robot Locker roster inputs and other ownership consumers only after each shows parity, including free agents and two-way assets. Leave published imports and Pages deploys operational throughout.
4. **Standings and archives.** Import current Fantrax weekly and playoff rows, Yahoo 2023–2025 data, season summaries, and all-star selections according to source coverage. Preserve raw records, scoring rules, edition-specific team names and corrections. Compare record book, playoff views, category standings, title odds and achievement inputs year by year with current frontend calculations before switching services. Keep static recap HTML and public URLs.
5. **Rankings and performance.** Store versioned provider snapshots and calculated values by asset, season or as-of date and methodology. Reuse existing import outputs and scoring logic until parity is demonstrated. Check ranking ties, provisional ratings, performance versus dynasty, order and source attribution. Move the static snapshot consumers independently.
6. **Authenticated browser state.** Add users and league/team membership with commissioner and member permissions. Draft migration must preserve backup validation, order, events, totals, active/minor/auction constraints and server clock deadlines. Check the sibling draft scaffold and any real records before planning a transfer. Use transactional commands and version checks for concurrent drafts, then migrate browser backups through an explicit authenticated restore flow. For Robot Locker, agree on team-shared versus personal outfits before introducing a write API. Revalidate equipment and achievement eligibility against backend history and let signed-in owners review and import existing local saved looks. Keep the source browser copy until successful verification. Exercise concurrent updates, unauthorized writes, cross-team isolation and retries.

## Approval requested

Approve or revise the feature packages, schema and read contract, especially the franchise crosswalk, role-specific asset model and snapshot-based roster history. Confirm the standalone API as the destination and reserve decisions about the sibling draft scaffold, production hosting, and future shared state ownership for their respective phases. The first implementation scope is Flyway, the core read API and a repeatable local roster import. Angular cutover follows that scope as a separate review.
