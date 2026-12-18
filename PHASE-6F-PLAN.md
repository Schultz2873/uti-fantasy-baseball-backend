# Phase 6F - Database-powered Trade Analyzer

## Decision and scope

### 6F.1 and 6F.2 local checkpoint · December 17, 2026

The frontend docs/phase-6f/trade-study.md records the approved grading and roster rules. The local preview preserves individual Dynasty and Performance scores and grades the absolute market difference divided by the larger full package. Through 5% both get A−. Above 50% the larger and smaller returns receive A+ and F. Empty, incomplete or both-zero totals have no definitive grade. The Trout example yields +117.12 to BTA and −117.12 to Dixon. Only distinct explicitly designated required drops affect owner impact, separately from market grades. Picks use no current slots. All 30 scenarios were checked. External ranks and nonlinear prices remain outside the app.

The isolated December 16 V5 restore has 397 role-specific assets across ten teams and 396 players. 328 direct links, 55 reviewed, one rank-only and 13 unlinked profiles. Preserve missing scores. 335 dynasty and 346 Performance ratings, 12 missing both. Ohtani H/P remain independent. Hitter/pitcher season coverage for 2023 through 2026 is 132/103, 146/117, 172/140 and 197/152. 39 have no matching season. The preview uses bundled historical scores only. Static and production preview controls remain disabled.

### Future work pending approval

6F.3 remains on hold. Use Category Leaders and Fantasy Week scoring including SV+H = saves + holds − blown saves.  Extend the existing Angular analyzer with **Roster history** beside its two existing valuation modes. Answer “How did the players on these two hypothetical rosters perform in a selected MLB season?” separately from “What does the dynasty model estimate each package is worth?” Neither answer guarantees future production. Keep trade choices local, reversible and hypothetical. There is no transaction, lineup submission, owner recommendation or trade acceptance endpoint.

Use the V5 public roster and MLB statistics foundation. V6 synchronization, live flags, Spring AI and new tables are unnecessary for the first release. Keep Phase 6E.5 on hold under its own [runbook](PHASE-6E-PLAN.md), with backend runtime pinned to `2d4d0c81b97b444fd6c2ecd646ba0104ddec5d1c`. Use separate future feature commits and default-off controls. No changes to existing jobs, exporter pins, database grants or deployment settings are proposed for this planning checkpoint.

## Current implementation reviewed

Paths in this section refer to the sibling frontend checkout. Preserve the current route, document wrapper, Angular page, OnPush side component, signal state and responsive styles under `src/pages/uti-trade-analyzer/` and `src/styles/trade-analyzer.css`.

| Current path | Behavior and implication |
| --- | --- |
| `trade-analyzer-data.ts`, `data/players.js` | The browser loads the player module, global UTI_ROSTERS and TOP_100_PLAYERS and supporting modules. The player pipeline combines maintained estimates, the weighted MLB regular-season snapshot, optional FantasyPros fallback, FantraxHQ rankings and league adjustments. The checked-in MLB snapshot weights 2026/2025/2024 at 60/30/10. The generated player-values.js is a downstream export. Keep this pipeline isolated from raw season totals. |
| `src/domain/trades/trade-rosters.mjs` | Resets the pool to Free Agent, reconciles normalized names and aliases with the static roster, and adds unresolved players as unrated. The current key uses a local ID or normalized name. Duplicate names, club changes and two roles can make those joins ambiguous. Retain this behavior only for the dated legacy view. |
| `scripts/fantrax/fantrax-player-scores.mjs` | Applies imported 2026 actual Fantrax scores, ranks and stats by name, optional role suffix and club tiebreaker. Unmatched scores are null. The Performance view uses the exported score directly. Do not apply league adjustments twice or relabel this as an MLB projection. |
| `scripts/player-values/dynasty-outlook.mjs` | Dynasty defaults to an expert-rank anchor of 100 / sqrt(1 + (rank - 1) / 25). Actual scores contribute up to 30% using 60/30/10 recency and workload reliability capped at 500 AB, 150 starter IP or 60 other pitcher IP. Missing rank means no baseline. Keep confidence, source dates and sample breakdown visible. |
| `trade-analyzer-state.ts`, `trade-analyzer-model.ts`, `trade-analyzer-side.*` | Two team selectors, filtered search, add/remove/clear, selected roster table, team-change pruning, score toggle, package tiers, fit grades, category edges, risk, age and prospect notes already work. Team names, needs and pick multipliers are configured locally. Picks cover 2027 and 2028 rounds 1–5, with starting estimates 45/28/18/10/6. They are hypothetical. |
| `src/domain/trades/trade-package-values.mjs` and `baseball-tiers.mjs` | Multi-player and unequal packages already work. Optional slot adjustment deducts the median of the ten best available rated free agents (or fewer if necessary) per extra player from the larger outgoing package, floored at zero. Picks consume no slots. Relative value gaps use 5%, 12% and 22% thresholds. Empty or unrated packages suppress a definitive verdict. |

Current category edges sum modeled category scores of the received packages and show the six largest absolute differences. Fit grades use configured team needs. Neither calculates the resulting roster's weighted rates. Keep those insights clearly labeled as estimates. The legacy model includes hitter SO and pitching W, L and QS, and its NS definition differs from the published leaders. Do not silently change the historical meaning of existing grades or exported scores.

## Proposed user flow and identity

1. Load the configured roster season (currently 2027) and show the roster observation date. Default history to the latest available completed season in 2023–2026. Keep the year selector independent of roster season and weekly standings configuration.
2. Select two distinct season teams. Preserve the current two-column “sends” builder and show the opposite side as “receives”. Search locally by normalized display name, alias, MLB club, position and role, or exact asset UUID. Display role, owner, roster status and an unambiguous identifier for collisions. Filter to the sending roster. Use the selected roster table as an alternate add path.
3. Store ordered selections as typed references. A player key is `asset:<assetId>`. A hypothetical pick key includes original season-team UUID, year and round. Keep the current owner separate if actual pick ownership later becomes available. Never invent a database UUID, project picks into statistics or claim an owner controls a pick without evidence.
4. Reject same teams, duplicate keys across either side, wrong owners, missing assets and stale snapshot IDs. Changing a team prunes invalid assets with a visible explanation. Preserve valid selections across season and mode changes. An empty side is a draft preview. Require both packages for a verdict. Picks-only deals have no baseball-stat impact. Keep a missing model score distinct from zero.
5. Compute A after as (A before minus A sends) union B sends, with the inverse for B. Use asset sets, never subtract ratios. Support arbitrary subsets of each bounded roster. Show actual headcount and slot difference on both sides. A two-for-one creates an extra slot on one team and an extra player on the other. Do not silently cut, fill or enforce unverified lineup rules. A future explicit cut/add scenario must identify the actual asset.
6. Start with all rostered players including reserves, injured and minors, showing status and workload coverage. Compare full MLB seasons for the *current* roster membership. This cannot reconstruct former owners, active-lineup outcomes, weekly wins or standings. A future active-only scenario needs explicit post-trade slot choices. Keep package replacement estimates out of historical math.

Use `season_team.id` for API team identity, `player_asset.id` for selection and ownership, and `player.id` for joined MLB facts. A single person may have HITTER and PITCHER assets with different owners. Only move the selected role. Each role consumes only its own stat line. Keep MLB IDs nullable and Fantrax identifiers as a collection, empty when absent. Reuse verified asset mappings, then exact role-specific provider identifiers or an unambiguous MLB ID plus role for optional valuation enrichment. Never join estimates by name alone in API mode. Do not copy a combined two-way valuation to both roles. Keep unresolved estimates unscored and reviewable.

## Data availability and boundaries

| Available today | Proposed use |
| --- | --- |
| league, season, season_team, aliases, roster_snapshot, roster_snapshot_team, roster_entry | Resolve both teams in one league and season from one published observation. Include snapshot UUID, observed date, import time, owner, slot, status, display order, position and team. |
| player, player_asset, player_asset_identifier | Return all rostered assets, including unranked prospects. Person attributes may be null. Non-rostered MLB players do not automatically become fantasy assets or a verified free-agent pool. |
| mlb_stat_observation, mlb_batting_total, mlb_pitching_total, optional club membership | Use raw regular-season components from one observation per season. Do not sum revisions, club splits or weighted snapshots. V4 added nullable holds and other fields. Determine actual per-season coverage during preflight. |
| mlb_period_revision, mlb_scoring_period, mlb_period_game, mlb_period_game_fact, mlb_period_leader | Optional later drill-down tied to a specific revision. Leader rows alone cannot reconstruct rosters or player totals. Weekly eligibility and deadlines are separate from season comparisons. |
| Outside the current database contract | Keep static Fantrax scores, rankings, prospect flags, weighted snapshots, model parameters, pick values and team needs as dated optional enrichments. Do not infer actual picks, salaries, projections, injuries beyond roster status or fantasy-market prices from MLB totals. |

## Read API and query design

Reuse `LeagueApi.seasonTeams` and `seasonRosters` in `src/shared/league-api/`, which already validate roster snapshot coherence. Existing GETs for leagues, seasons, teams and `teams/{teamId}/roster?season=2027` supply the builder. Support the existing asOf behavior separately from stat season. Existing player-stats batting and pitching endpoints support individual drill-down and parity tests. Fetching them once per asset per year would multiply requests and allow mixed revisions. Leader endpoints omit nonleaders and apply eligibility filters.

Propose one additional public, read-only, explicitly allowlisted GET under `/api/v1` when history is opened. Example shape with placeholders follows.

```text
GET /api/v1/trade-analysis/history?league=uti&rosterSeason=2027&snapshotId={uuid}&teamA={seasonTeamUuid}&teamB={seasonTeamUuid}&from=2023&through=2026
```

- Required scope is the allowed league, current roster season, matching latest published snapshot, two distinct member teams and one to four contiguous supported seasons. No public arbitrary ID enumeration or client-supplied SQL, metrics, weights or trade choices. Normalize pair ordering in the cache and associate results by team ID.
- Response fields: `schemaVersion`, `categoryVersion`, `leagueId`, `rosterSeason`, `snapshotId`, `observedOn`, `importedAt`, `teamIds[]`, `seasons[]` and `assets[]`. Each season has year, observation UUID or null, export version, observed time and coverage state. Each asset has assetId, playerId, ownerTeamId, role and one line per requested year. Each line has year, status, nullable role-specific raw fields and missing-field names. A missing season still appears. No duplicate names as object keys, credential data, owner contact details or internal audit messages.
- Example status vocabulary: `AVAILABLE`, `PARTIAL`, `NO_ROLE_STATS`, `NO_OBSERVATION`, `UNRESOLVED_IDENTITY`. A known player without an MLB ID may still have verified facts by player UUID. Separate identity gaps from an absent line. Return 200 for valid partial data, 400 for invalid filters, 404 for inaccessible scope, 409 for a superseded snapshot and 503 for temporary failure. Refresh once on 409, revalidate selections and explain removals. Never merge two roster dates.
- Implement later as a Spring feature with validated request, DTOs, read-only service transaction and bounded repository queries. Use a repeatable read or single statement to resolve roster and season observation IDs, then restrict all rows to those IDs. Select latest published regular-season observation per season ordered by observed_at, imported_at and id descending, consistent with player details. Surface missing fields on older export versions. Never substitute a different revision just for one category.
- Resolve membership via snapshot and season_team_id. Join assets to people once. Generate requested years and left join matching totals by (observation_id, player_id) with explicit role predicates. Preaggregate identifiers separately to prevent row multiplication. Use season totals once even after MLB club changes. Validate unique (assetId, year) and exact roster coverage before returning. No migration or new database role expected. Inspect existing keys and EXPLAIN ANALYZE on an isolated clone before proposing any index.
- Alternative of POSTing packages for each change adds round trips and expands the public method allowlist. Prefer pure TypeScript calculations over the bounded raw data. Keep the backend authoritative for identity, membership, raw values and revisions. Reconsider server computation only for authenticated saved scenarios or independent model execution.

## Historical calculations

Use the published UTI leader definitions as the proposed 12-category contract. Validate against the league's scoring settings and existing backend fixtures before launch, especially the bullpen label. These are per-season roster totals, with no league-leader qualifying thresholds. Higher is favorable except for ERA, WHIP and BAA. Sum integer components first over the eligible role and year. Each slash below divides summed components.

| Category | Role | Calculation |
| --- | --- | --- |
| R | Hitter | Runs |
| HR | Hitter | Home runs |
| RBI | Hitter | Runs batted in |
| NSB | Hitter | Stolen bases minus caught stealing |
| AVG | Hitter | Hits / at-bats |
| TB | Hitter | Total bases |
| BB | Hitter | Walks drawn |
| K | Pitcher | Strikeouts recorded |
| SV+H | Pitcher | Saves plus holds minus blown saves, following the current leaderboard SQL. Show the full formula. The legacy NS heuristic omits holds. |
| ERA | Pitcher | 27 × earned runs / outs |
| WHIP | Pitcher | 3 × (hits allowed + walks allowed) / outs |
| BAA | Pitcher | Hits allowed / opponent at-bats |

- Display before, after and signed after-minus-before for each team. Use the raw sign for the numeric delta and explicit better/worse text using category direction. Compare unrounded values. Use integer counts, two decimals for ERA and three for AVG, WHIP and BAA. Show a small-change indicator when display rounding hides a real difference. Baseball 5.2 IP equals 17 outs, never 5.2 decimal innings.
- Example: 1 hit in 2 AB plus 9 in 30 yields 10/32 = .313 displayed with half-up rounding. Removing the 1-for-2 player leaves .300. For 5 ER, 8 hits allowed, 4 walks, 27 outs and 36 opponent AB, ERA is 5.00, WHIP is 1.333 and BAA is .222. For 4 saves, 3 holds and 2 blown saves the published category is 5. Preserve legitimate negative net counts.
- Zero is a measured value. Null is unknown. Require every component of a category on a given line, especially holds, opponent AB and outs. Exclude an incomplete line from both numerator and denominator for that category only. Include recorded zero-out events with valid components in the pooled numerator. A zero combined denominator gives undefined, displayed as an em dash. No covered players means unavailable. Preserve a real zero workload separately from no line.
- Show contributing/eligible counts, missing names, AB or outs and sample warnings per team, role and season. Partial totals may be shown as known subtotals. Suppress a definitive delta or edge if either side of a before/after pair lacks required coverage. A prospect without MLB history remains selectable, may carry an independent expert value and has no fabricated zero season. No imputation from minor leagues or another role.
- Show 2023?2026 as chronological columns or accessible trend rows with gaps, workload, sample and observation dates. Default to separate seasons. An optional pooled range sums counts once and recomputes ratios across all included lines. Provide matched-year comparisons when both sides have coverage. Flag partial seasons. Do not annualize, extrapolate or quietly apply the legacy recency weights.

## Interaction, performance and resilience

- Keep existing page URL, hero, team pickers, search menus, selected chips, clear control, tiers, package totals, mode selector, expandable insights and roster table. Add a separate historical panel with a season selector and visible dates for roster, stats and valuation. Keep the grade and value-gap banner in the estimate view. Historical view has no winner. Explain that uneven rosters can change volume alone.
- Desktop shows both teams' before/after/delta columns grouped by batting and pitching. On mobile stack builders, keep compact package counts in view and switch the comparison between teams without losing state. Use an expandable row for raw components and trends. Preserve focus after add/remove, keyboard selection, Escape, descriptive buttons, live announcements, table headers, text indicators alongside color and a reduced-motion alternative. Test at 320, 375, 768 and 1280 px.
- Extend TradeAnalyzerData with independent roster, optional estimate and history adapters. Keep TradeAnalyzerState as the signal coordinator, with a pure typed domain module for membership and math. Do not couple it to Team page lineup mapping. Defer importing heavy scoring modules until needed. A failed valuation load must leave database history usable and vice versa.
- Use local maps keyed by asset and year. One pair request per snapshot/range, no calls per keystroke, pick, removal or mode change. Ignore late responses after a team change. Recompute the two small rosters from scratch initially. Profile before adding incremental sums. Proposed budgets for the current league are at most four set queries per pair, under 250 KiB compressed for four seasons, warm p95 under 500 ms and under 50 ms per local edit. Measure cold/warm SQL, transfer, browser work and parallel clients before acceptance. These are targets, not observations.
- Add explicit expiry/refresh for the current indefinitely memoized roster promises. Evict failed loads. Revalidate the latest snapshot and season revision IDs on refresh and after a short TTL (proposed 60 seconds). Use ETag based on league, season, snapshot, canonical team pair, requested range, ordered observation IDs including missing markers and schema/category versions. Validate the current snapshot before 304. Cache only bounded read results. No trade drafts, valuations or API secrets in shared cache keys or logs.
- If roster API fails, display a dated, clearly marked legacy static mode via the existing fallback. Do not mix local IDs with a live snapshot or silently transfer a draft by name. If history alone fails, keep verified selections and offer retry. If the static free-agent pool cannot be reconciled to current ownership, disable replacement adjustment with a reason. Keep the legacy estimate available separately. No upstream provider requests on analyzer interactions.

## Later valuation and Spring AI work

Keep three separately dated outputs. Historical production is observed. Dynasty value is a provisional market/model estimate. Projections require a future approved source or validated model with target year, role, projected playing time, uncertainty, source rights, input cutoff and model version. Keep raw historical observations immutable. For future normalized estimates key by asset, model, horizon and as-of date. Record rank coverage, confidence, components and source revisions. Record picks separately by origin and ownership history. Test season-by-season out-of-sample error without future leakage. Avoid double-counting age, risk or league adjustments already reflected in rankings. Show scenario ranges instead of guaranteed outcomes.

Consider an opt-in backend Spring AI narrative only after deterministic results are stable. Provide a bounded structured payload of verified deltas, dates, gaps and model explanations. Treat names as data. Never give the model database writes, provider credentials, unrestricted SQL or authority to calculate scores or execute a trade. Validate numeric statements against deterministic outputs, reject invented claims and label generated text. Require separate authorization, privacy review, provider controls, quotas, timeouts and a kill switch. Keep the full analyzer usable without AI.

## Delivery and acceptance

| Step | Scope and exit test |
| --- | --- |
| 6F.1 Baseline | Freeze representative legacy fixture outputs, confirm the 12 formulas and labeling, audit ID/rank coverage and per-year denominators on a disposable restore. Record missing holds and two-way exceptions. |
| 6F.2 Roster adapter | Add a default-off analyzer flag and UUID selection with a dated static fallback. Verify existing route, modes, picks, team filters and valid selections survive. No production roster writes. |
| 6F.3 History API | Implement the bounded GET and shared Angular DTO/client in independent changes. Verify allowlist, GET/HEAD, expected CORS, rejected writes, schema compatibility, plan and payload budgets. |
| 6F.4 Comparisons | Add pure aggregation, before/after membership, trends and accessible UI. Validate fixture parity with direct SQL and representative player details. Keep feature off until review. |
| 6F.5 Pilot | Review partial coverage, request counts, cache invalidation, mobile layout and performance on a local restore. Roll out read API before the separately approved frontend flag. Roll back by disabling the analyzer flag and returning to the static mode. No database reversal required. |
| Later | Independently review projection licensing, versioned valuations, real pick ownership and Spring AI. None blocks historical comparisons. |

### Automated test matrix

- Preserve existing trade ownership, package-value, baseball-tier, dynasty-outlook, player-stat and Fantrax-score fixtures. Test exact threshold boundaries, a missing free-agent pool, no negative adjusted package, zero-valued vs unrated players and picks in Performance mode.
- Property tests for identity and swaps: duplicate names and aliases, same MLB person split across owners, two roles on one roster, absent Fantrax ID, no MLB ID, stale snapshot, changed ownership, duplicate selection, 1-for-3, 2-for-2, pick-only, empty packages, undo and swapping sides. The combined asset multiset and covered counting totals must be conserved. Ratios need not be.
- Golden math cases for all twelve categories, unequal workloads, zero and fractional innings, zero AB, missing components, one unobserved year, multi-club lines, negative nets and rounding boundaries. Assert partial data never produces a confident historical winner.
- Backend tests with disposable PostgreSQL and multiple revisions per season. Check left joins, empty ranges, role filtering, cross-league rejection, stale-ID conflicts, SQL query counts, concurrent imports, ETag/304 semantics and a read-only transaction with unchanged fingerprints. Verify no provider network calls.
- Angular HTTP fixtures for coherent versus mixed snapshots, cancellation and retry, independent adapter failures and static-only builds. Browser tests for keyboard, focus, accessible status text, mobile widths and no extra network calls while editing. Run backend Maven verification, collector tests, frontend npm.cmd test and npm.cmd run build when implementation begins.

Open product decisions for implementation review are the official bullpen label/rule if it differs from the published SQL, whether to add an active-lineup scenario, acceptable minimum samples and how to source real pick ownership and projections. Start with transparent coverage and the all-rostered historical scenario above.
