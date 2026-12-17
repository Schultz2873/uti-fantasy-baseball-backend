# Phase 6E · Automatic MLB statistics synchronization

## Phase 6E.5 release candidate - December 17, 2026 UTC

**Hold production deployment.** The supervised roster import passed on V5. Verify the next automatic authenticated run at 13:45 UTC, including the receipt, ownership and public API. The 2026 MLB rehearsal used a stored schedule after a provider request-limit warning. Repeat the local 2026 dry run after the limit clears and require `weeksMetrics.scheduleSource=FANTRAX`, 24 periods and successful weekly and season results. Stop on fallback, skipped work or partial output. Obtain separate release approval and a fresh restore-verified backup after the latest roster writes.

Use backend `2d4d0c81b97b444fd6c2ecd646ba0104ddec5d1c` for both the API and MLB worker. It includes the schedule authentication fix from `229836aceebc43cf65273933a09a38f0bab6aac1`. The later documentation commit changed no runtime code. Keep the V5 roster worker on `46e89bc78fc0ed818299383a1f23394ee384d1c2` with exporter `12781d1f07dc17fa4f77d6be8b8bef405ad3f237`. The two worker pins serve different purposes. The MLB season exporter remains `ea991a6590cccac9dc327ba01034d8eab799318c`. Its two bundled files matched the pinned Git blobs. It reads MLB Stats API data. The backend schedule collector sends the runtime key to Fantrax in the POST body, rejects redirects and sanitizes errors. No account secret was needed. Keep the key off the API, frontend build, image layers and command line. Inject it by name at runtime. Restrict Docker daemon access and avoid dumping container environment or request bodies.

### Shared Fantrax allowance review

The MLB worker requests the league schedule on every eligible execution, even with stored periods. A valid HTTP 200 JSON warning fails schedule validation after the request returns. With a usable checkpoint this yields STORED, potentially with exit 0. A missing checkpoint fails the weekly component. The retry loop handles HTTP 408, 429, 5xx and transient transport or parsing failures with up to four total attempts. A Retry-After above 60 seconds stops the loop. Shorter delays use the larger of the provider delay and linear backoff, with jitter. Offline mocked responses confirmed one attempt for a 200 warning, four for 429 without a retry header and one for 429 with Retry-After of 120 seconds.

There is no persistent cooldown across jobs. Twice-daily MLB runs could make eight schedule attempts per day under repeated unhinted 429 responses. The daily Railway roster export starts three concurrent calls without automatic retries. If enabled on the same credential, the static roster workflow adds two daily calls. Each weekly results import can make 26 calls for a completed 24-period season (league, matchups, standings), including on the correction pass. These are request counts, not a verified quota or proof of how rejected requests are charged.

Keep restart policy Never. Inspect weeksMetrics.fantraxRequests and scheduleSource on every commissioning run. On repeated throttling, stop manual retries and hold MLB scheduling, preserve the daily roster window and coordinate other users of the key. Honor provider reset guidance before one supervised retry. For future hardening, persist a shared cooldown for both 429 and recognized 200 throttle warnings and refresh completed historical schedules less often. No production retry behavior changed in this checkpoint.

### Local candidate evidence

- Linux amd64 API image ID `sha256:5ee9c28be4c1939e92f0ae3da857d7f59ac7eb3fe8b2db932263a1775ce9ae76` and MLB image ID `sha256:5987a9805e74023d27fd545afb30927ac832658cbcfd0e748066760e24f67a36` ran as 10001:10001. These identify local builds. Record Railway deployment IDs and build metadata separately.
- The December 16 pre-recovery dump (SHA-256 `5257cccfc73084c17b1e8cebe817244cb8a2abca1aea77a3a89074b90bef916f`) matched all 25 public table fingerprints on PostgreSQL 18.7. V6 preserved all 24 application tables and the complete original five Flyway rows. V1-V6 checksums in order were `-1464250745, 872281032, -275925447, 631627511, -453162280, 763834129`. Both new tables started empty.
- The restricted MLB role had no elevated role flags or roster writes. A 2026 dry run checked 585 games using 587 period requests and 33 season requests. It returned UNCHANGED with 2,339 games, 751 batting and 868 pitching rows. The authenticated request hit a provider limit and fell back to STORED. The default-entrypoint 2026 commissioning retry with a two-game limit also returned STORED, UNCHANGED and exit 0. No retry interval was supplied. The 2027 dry run fetched all 26 periods directly from FANTRAX and correctly deferred preseason totals. All three left all fingerprints unchanged. The full 2026 cgroup peak was 688,549,888 bytes (656.7 MiB) with 1 GiB enforced and swap disabled. Retain 1 GiB for commissioning and monitor real peak, OOM events and duration.
- Authenticated V5 roster dry run rolled back on V6. Local apply added one snapshot, ten team rows, 397 entries and one successful receipt with zero unresolved identities. Only those four tables changed. The newer-schema warning was expected. Before and after apply the local API returned health UP, league, season, ten team rosters, player batting and pitching, 24 historical weeks and both 12-category leaderboards with no live freshness. CORS passed, private actuator returned 404 and POST returned 405. Rebuilding the V5 API at 46e89bc and starting it on the same V6 database reproduced these checks without changing any database fingerprint.
- Passed 20 Maven tests including integration and archived replay, five collector tests, 97 frontend tests, script type checking and the production build of 11 Angular pages plus the static archive. No production connection was used for this rehearsal.
- A separate synthetic Linux run with dummy authentication passed import, unchanged replay, correction, a deliberate partial failure (exit 1) and recovery. Git Bash used the built images, Windows bind paths and equivalent Node assertions for jq. The fixture harness now pins the recovered roster exporter and checks POST authentication.

Status as of December 13, 2026. Phase 6D is published on GitHub Pages and the V5 weekly and season APIs are live. Phase 6E adopts a hybrid model. A scheduled worker keeps finalized data durable and up to date even with no website traffic. Independently gated, on-demand Spring Boot reads provide more recent current-season and Fantasy Week results when MLB is available. Deployment, schema changes and scheduling require a separate approval.

## On-demand current-season leaders · Phase 6E.2

The pre-PostgreSQL Angular Home loaded two MLB bulk season requests on mount or refresh without polling. It used `GET https://statsapi.mlb.com/api/v1/stats?stats=season&group={hitting|pitching}&playerPool=all&sportIds=1&gameType=R&season={year}&limit=5000`. Those responses advertised a five-minute upstream cache in the December verification. The MLB game replay contained in-progress statistics, but it does not establish that the bulk season calls do. Observe both endpoints during an actual MLB regular-season game, record a scoring event and its appearance before Final, and measure upstream lag before describing these totals as live.

The local Phase 6E.2 slice uses the existing category leaders route with an explicit `onDemand=true` request, still protected by the existing public route gate and CORS. The backend flag `MLB_ON_DEMAND_CATEGORY_LEADERS_ENABLED` defaults to false. `MLB_CATEGORY_LEADERS_CACHE_TTL` defaults to `PT5M`. One cache per API instance is shared among its requests, coalesces concurrent misses and briefly backs off on failure. Before adding replicas, either accept one fetch per replica per TTL or introduce a shared cache and cross-replica coordination. Require both groups, source count parity, season and group identity, unique MLB IDs, recognized club labels and complete category coverage. Keep the existing workload minimums and source-order tie behavior. Verify club metadata, rates and ties on recorded data before production activation. The legacy bulk feed has a cheaper club lookup than the expanded V2 exporter. It must earn parity on traded and newly rostered players before activation.

Cache only rankings and source timing. Join the latest roster by MLB ID and hitter/pitcher role on each read. No read-through result writes player or statistics tables. On upstream errors, serve the newest usable same-season cached or V2 stored result with an explicit fallback state. A failed or partial payload cannot displace a good result. Historical season requests continue through the stored path.

Local Angular can opt in, while its production switch stays false. Current-season requests in that mode bypass the client lifetime season cache and use the backend cache on page reload, mode revisit or manual **Refresh stats**. Refresh does not bypass server coalescing or the TTL. Preserve prior visible cards while refreshing. Display the MLB check or observation time in a compact note, distinguish stale fallback, and keep roster snapshot freshness separate. Full Season's existing legacy fallback remains for its established non-opt-in path. The opted-in current-season path goes through Spring Boot. No design or routing changes are needed.

Local checkpoint: on the isolated V5 rehearsal database, the bulk 2026 response matched all 12 stored category cards, including tie order, club labels and current ownership. Eight concurrent requests shared one result. The 2025 request remained on the stored path. All 16 backend tests and 93 frontend tests passed, and the Angular production build succeeded. This verifies off-season parity and cache behavior. It does not establish midgame freshness or Opening Week completeness.

## Provisional Fantasy Week overlay · Phase 6E.3

The backend checkpoint for 6E.1 and 6E.2 is `2b766de` on `origin/master`, including the 6E.2 commit `8e1c6f3`. The frontend checkpoints are `ea991a65` for 6E.2 and `593e7ace` on `origin/redesign` for the combined roadmap. The checkpoint push left frontend `main` at `ea991a65`, and GitHub Pages only deploys from `main`.

The locally implemented overlay uses the existing `GET /api/v1/fantasy-period-leaders?season=…&period=…&onDemand=true` route under the existing public route gate. `MLB_LIVE_PERIOD_LEADERS_ENABLED` and Angular's production `liveFantasyPeriodLeaders` both default off. The frontend requests it only in the active scoring interval and the backend independently enforces the inclusive start and exclusive end. Historical weeks use PostgreSQL and the separate 6E.2 flags still default off. The public API adds optional freshness metadata. No new database migration or write path is needed.

The backend reads the MLB regular-season schedule over the scoring window plus a date on either side, filters by the original official game start instant, and fetches the cumulative box for each eligible unpublished `gamePk`. The next successful feed replaces the prior box for the same game. Doubleheaders keep separate IDs, postponed games enter after MLB marks the replacement listing started, and resumed listings retain the original game attribution. A completed box can appear before synchronization. A repeatable-read SQL query always prefers an already published game over its cached box, even if the cache predates a worker commit. The worker handles corrections to already published games. The overlay uses the same 12-category ranking SQL with rate qualification recalculated from the effective game count. Owners come from the current roster and MLB ID plus fantasy role.

One shared cache per API instance coalesces requests for the active window. `MLB_LIVE_PERIOD_LEADERS_CACHE_TTL` defaults to `PT5M`. A refresh uses one schedule call and at most 36 box scores in batches of six, with an eight-second collection deadline. On failure, new upstream work backs off for 30 seconds. A previous complete feed remains usable for up to two hours, then the latest published revision supplies the fallback. Neither failure path writes to PostgreSQL or requests season totals. The UI keeps cards visible during refresh, reuses **Refresh stats**, keeps MLB timing separate from the Fantrax snapshot and shows provisional, finalized or stale status.

### Local overlay verification

- Replayed the official Yankees–Giants game `823244` from the second inning, seventh inning and Final on March 25, 2026. The normalized cumulative hitting totals progressed from 6 to 11 to 13 hits. A PostgreSQL integration replay verified that the same game contributed only once while live, when newly final and after an intervening worker publication. An audited 2026 rebuild retained the same fingerprint for all 812 winners across 24 periods using the shared ranking SQL.
- Tested concurrent callers, retry backoff, fallback expiry, incomplete schedules, partial boxes, two-way ownership, exact cutoff instants, doubleheaders, postponements and suspended listings. The complete backend suite with the official replay and PostgreSQL passed 20 tests, and 94 frontend tests plus the Angular production build passed.
- One public timestamp listing and three archived feed requests took about 1.04 seconds total, with the three feeds retrieved in parallel. Their local normalization took 17.4 ms and allocated about 2.76 MiB on the test thread, including parsing the full archived payloads. The three normalized snapshots totaled 15.7 KB serialized. A warm two-game PostgreSQL ranking and ownership query took 5.8 ms on loopback. These measurements cover archival retrieval and a small local fixture. They do not establish full-scoreboard production latency or resident memory.
- Before enabling the flags, rehearse with a full active scoreboard and measure provider lag, cache hit rate, SQL latency and memory under visitor load. A published correction remains under the scheduled worker's cadence. Simultaneous API replicas each have their own cache. On failure or rollback, turn the live-week backend flag off to serve the existing finalized path and keep the frontend flag off until the API pilot passes.

## What we can reuse

| Area | Existing implementation | Phase 6E use |
| --- | --- | --- |
| Full-season export | Angular repository `scripts/player-values/update-mlb-stat-values.mjs --export-season-v2` fetches MLB totals, source display order and club splits. It has a separate weighted trade snapshot mode. | Pin and run the V2 export only. Keep the weighted Pages workflow independent. |
| Full-season import and reads | Java `MlbSeasonExport`, `MlbStatisticsImport`, and `import-mlb-stats`. V3 stores complete observations and V4 adds expanded fields and clubs. `CategoryLeaders` computes season cards from the latest V2 observation. | Reuse validation, content hashes, append-only observations and existing read queries. Keep batting and pitching published together. |
| Weekly export | Backend `scripts/export-mlb-fantasy-periods.mjs` reads Fantrax scoring windows and MLB regular-season schedule and final box scores. It supports a deliberate `--resume` cache. | Reuse period and game normalization. Add a delta collection mode with explicit freshness. The interrupted-export cache cannot drive ongoing correction detection. |
| Weekly import and reads | `MlbPeriodImport` and V5 store games, facts, scoring periods, complete revisions and precomputed winners. The current CLI replaces all weekly facts for the requested season and rejects exports missing previously imported games. | Keep the complete CLI for reviewed manual imports. Add a delta writer that shares the existing validation and ranking SQL. Keep the API contract and role-specific owner join. |
| Railway worker | `Dockerfile.sync` and `scripts/run-fantrax-sync.sh` run a pinned Node exporter and Java CLI in a private one-shot service. The Fantrax cron runs at 13:45 UTC. | Reuse its packaging, commit pinning, nonroot build checks and bounded process lifetime. Create an independent service and deployment schedule. |

V1–V2 own league and roster data. V3–V5 own the existing MLB observations and period data. Existing roster, season and period writers share transaction advisory lock `1946250811` because they can touch common player identities. The frontend remains read-only and keeps Full Season fallback and weekly empty states. The 2022 archive remains standings-only. Phase 6E does not reconstruct 2023–2025 Yahoo periods.

## Worker and publication

Use a private Railway service named `mlb-statistics-sync` from the backend repository. `Dockerfile.mlb-sync` packages a one-shot Spring Boot command, the period collectors, and the frontend V2 exporter pinned to `ea991a6590cccac9dc327ba01034d8eab799318c`. The image runs as UID 10001 and defaults to dry run. Use one replica, no public domain and restart policy Never. Use a private SSL JDBC connection and a reviewed MLB writer role. Grant reads and writes needed for MLB tables and the existing player upsert, which conflicts only on the unchanged MLB ID. The worker needs no Fantrax roster credentials or permissions to change roster snapshots, fantasy assets or identifiers. It uses the same public Fantrax league schedule lookup as the period exporter.

Use a Java supervisor with a dedicated session-level MLB job lock, separate from the shared identity lock. A timer, manual retry, dry run or older worker instance that follows this entrypoint must skip if another MLB sync owns the lock. Acquire it before provider calls and release it only after child exporters and JDBC connections close. Verify lock ownership before publication and terminate the child if the supervising connection is lost. Keep the shared identity lock for short database publish transactions. Fetch and validate outside those transactions, bound the lock wait, and ensure no network calls or retry sleeps hold the shared lock. Railway cron skips overlapping scheduled runs while a service is active. The database lock also covers manual starts and separate deployments. Give the process an overall deadline and close all resources when it exits. [Railway cron behavior](https://docs.railway.com/cron-jobs) · [PostgreSQL advisory locks](https://www.postgresql.org/docs/18/explicit-locking.html#ADVISORY-LOCKS)

There are two independently atomic publication units per season:

- **Season totals.** Keep MLB's official season totals as the source of truth. Weekly coverage ends at UTI's last window, so weekly box scores cannot stand in for complete MLB season totals. Use the V2 exporter and existing importer to validate both groups and club coverage, preserve null versus zero and append a complete observation only when its canonical content changes. Full-season leaders read that observation directly. The first valid 2027 export must contain complete available hitting and pitching results with credible club coverage. Rehearse the existing club-split validation on Opening Week fixtures, including clubs that have yet to play or have postponed openers, before permitting automatic publication. Quarantine truncated responses and unexpected coverage changes. Review substantive corrections instead of assuming every field is monotonic.
- **Fantasy weeks.** Stage normalized changes keyed by MLB `gamePk`. Compare the official date, original start instant, status and canonical player-role-club fact hash. For changed games, upsert the game and transactionally replace only its fact rows, including removed lines from a corrected box score. An absent game in a delta never implies deletion. Publish the schedule, qualification metadata and a complete revision of precomputed leaders together. Start by re-running the existing ranking SQL over that season's V5 facts. A future measured optimization can copy unaffected period winners from the preceding revision and recompute affected periods with the same SQL semantics. Readers must see either the previous complete revision or the new complete revision. The worker may publish one unit when the other fails, record the run as partial and retry the failed unit. Their source timestamps remain independent.

Read the Fantrax scoring schedule as a separate input from MLB's game schedule. Preserve source offsets, convert the inclusive Fantrax end second to the existing exclusive bound and keep `start <= original game start < end`. Validate season/league ID, period numbers, contiguous boundaries, playoff flags and approved schedule fingerprints. Refresh the 2027 provisional schedule before opening. After a period has been published, stage and alert on changed boundaries before operator approval. If a boundary change is authorized, reassign the affected games and recompute affected periods in one complete revision. A temporary schedule failure may use the last reviewed schedule if the target season and windows are already approved. It must not infer missing windows. Continue the existing game-count-based qualification rules, all 12 category formulas, ties and MLB-ID ordering. Ownership remains a read-time lookup against the latest roster by MLB ID and fantasy role.

## Incremental collection and corrections

1. Fetch the whole regular-season schedule once per run. This cheap listing also discovers late finals and resumed games outside the lookback. Fetch the 30-club directory once on runs that actually collect boxes. Fetch box scores for new finals, status changes and due checks. Canceled, postponed and live listings do not contribute. The collector rejects a truncated schedule and a batch with an incomplete box score.
2. Recheck the previous two official dates once a day. Keep pending and suspended game IDs until the provider resolves them, even outside the normal window. Prefer a narrower incremental feed or conditional HTTP validation only after testing that it detects official stat corrections. Use provider `ETag` or `Last-Modified` values when verified, and compare the normalized content whenever a full response is received. No verified provider correction cursor or guaranteed quota was established, so retain a slower correction sweep.
3. Once a week, reconcile roughly one quarter of older finalized games in the active season so each game gets a broader check about once a month. After the last regular-season game, run a final full-season export and a paced correction sweep before archiving. Provide an operator-triggered review for an old season or game. Compare timestamps and versioned hashes and review official corrections that remove a previously published game ID or change its game attribution. Retain the prior complete revision in the meantime.
4. Distinct `gamePk` values preserve both games of a doubleheader. A postponed listing contributes only after the official replacement game finishes. Follow MLB's original official listing for a suspended game, use the finalized box score and deduplicate its resumed listing. Keep the source handling exercised by the Phase 6D collector. Cases that change the original listing need an explicit correction fixture and review before publish. Record games outside the approved fantasy windows as out of scope for weekly facts while retaining their contribution to the official season export.

The period collector starts at four concurrent box scores, with timed requests, a request budget, jittered retries and `Retry-After` handling. The pinned season exporter retains its existing timeout and retry policy within a separate per-run budget. A season report waits when MLB lists active games or a regular-season start falls inside the worker deadline. The pinned exporter requires nonempty club splits for all 30 clubs. Opening Week can therefore publish weekly data first and keep season totals unavailable until enough clubs have played and both official groups validate. Historical exports remain available for manual recovery. Review provider terms and pilot volumes before scheduling automatic operation.

## Additive V6 schema and receipts

The V6 migration adds two tables. Apply it through the migration owner before starting the worker. The worker disables Flyway at startup and checks for the reviewed V1–V6 history. Dry runs use rollback transactions and emit receipts to stdout. V1–V5 retain their original checksums.

- `mlb_sync_run` records run ID, release and exporter SHAs, trigger, target season, mode, timestamps, status, statistics for each unit, published observation and revision IDs, and bounded failure codes. Outcomes include committed, unchanged, partial, skipped and failed. Use short, separate receipt transactions to preserve an apply failure record. A diagnostic dry run should roll back the data changes and emit a structured receipt to logs. Record migration/application status separately since a CLI startup that invokes Flyway can otherwise mutate schema during a dry run.
- `mlb_game_sync_state` stores the last successful check time keyed by season and `gamePk`. V5 remains the source for published game attribution and normalized fact comparison. The next schedule fetch discovers pending and suspended games as they finalize. Older V5 games begin unchecked and enter the bounded correction rotation. The complete importer invalidates that season's tracking state when replacing facts. The incremental importer checks the revision it started from under the existing shared transaction lock.
- The worker uses the latest reviewed period schedule if the public Fantrax request fails. If a returned schedule changes published boundaries, the delta fails closed. Before the season produces game facts, same-count provisional windows can refresh automatically. A manual schedule or attribution correction needs a reviewed complete export.

Retain existing observations, snapshots and historical winner revisions. Keep private run logs and define a separate retention policy for operational receipts after measuring growth. Use a single structured log line per run plus sanitized, bounded errors. Log counts of new, unchanged, changed, retried, superseded and quarantined games. Include schedule fingerprint, source observation times, checkpoint and publication IDs. Alert on two consecutive failures, active-season staleness over 24 hours after expected finals, oversized run duration, unresolved suspended games and schedule changes. Treat off-season no-ops as expected. On termination, connect the next run's reconciliation to the old RUNNING receipt and verify committed hashes rather than assuming the former run failed.

## Schedule and 2027 transition

Start with `20 10,19 * * *` UTC during the season. The 10:20 run picks up overnight finals and refreshes complete season totals once daily. The 19:20 run discovers newly final games and corrections that missed the morning run. Check the live schedule and avoid an overlapping official game window when collecting the multi-request season export if a consistent clean read cannot be shown. Use the separate worker schedule away from Fantrax's 13:45 UTC run and let the common transaction lock handle incidental overlap.

In the offseason, run a weekly maintenance check at `20 10 * * 3` UTC after the final reconciliation. Keep season publication idle unless there is a correction or approved manual replay. To avoid missing the spring handoff, review the 2027 schedule and worker settings before its first regular-season game. An alternative is to leave the twice-daily cron in place and have the worker perform a cheap calendar/database gate, calling upstream services only on the weekly offseason tick. Start with a documented operator-controlled schedule and a runtime guard for preseason, unapproved seasons and empty exports. Keep the 2027 provisional schedule visible without fabricated stats. Start publishing only when official regular-season games finish and the corresponding validation passes. The V5 weekly collector and importer currently accept only 2026 and 2027. Future seasons require a reviewed league mapping and matching support in both. Exact Yahoo periods for earlier seasons are still a separate recovery task.

## Capacity and operating estimate

These are incremental planning assumptions, not production measurements or a provider quota. The Phase 6D rehearsal loaded 2,339 games, 69,778 facts and 812 winning entries, and measured 23.5 MiB for V5 tables and indexes. A separate read of the local V5 rehearsal measured about 3.0 MiB for eight batting/pitching observations' total tables and about 1.0 MiB for four V2 membership/club observations. That implies about 0.65 MiB of indexed data per new late-season V2 observation on this dataset. Earlier observations are smaller.

| Metric | Active 30-day estimate | Method |
| --- | --- | --- |
| MLB requests | About 2,400–4,800 before retries | Around 60 schedule checks, about 1,000–1,200 season and club requests, 450 new box scores, up to 900 recent rechecks and up to about 2,300 older checks late in the year. The V2 exporter uses 33 base requests per observation, plus individual corrections for unmatched traded-player club splits. |
| Game fact writes | About 13,500 new rows and 1,000–6,000 correction writes in a typical planning month | About 30 rows per game across roughly 450 games. A changed game may justify deleting and replacing a fact set. Measure actual changed-game rates. Unchanged boxes cause metadata/checkpoint writes at most and no fact rewrites. |
| Season temporal storage | Up to about 20 MiB/month and roughly 85,000–105,000 rows at late-season volume | One new daily observation at up to roughly 0.65 MiB. Includes totals, memberships and clubs. Skip identical payloads. |
| Period revisions | Roughly 5–16 MiB/month as a late-season planning range | At 30–60 revisions and up to about 812 winners per revision, about 24,000–49,000 winner rows at the upper workload, plus period rows and indexes. Actual observations may have fewer winners or revisions. |
| Total additional storage | Budget 0.15–0.30 GB per played season before WAL, backups and filesystem headroom | Combine one season of game facts with roughly six months of season observations and period materialization. Avoid repeatedly replacing the entire season, which would recreate roughly 70,000 weekly fact rows per changed run late in the year. Budget 2–3 times for peak working space until rehearsal confirms actual WAL, autovacuum and backup growth. |
| Railway worker compute | About $0.02–$0.12 per active month under the stated runtime assumptions | 60–220 running minutes including correction sweeps, averaging 0.25–0.75 vCPU and 0.4–0.8 GB RAM. Use $0.000463/vCPU-minute and $0.000231/GB-minute. Measure retries, JVM startup and actual utilization. |
| Railway storage and egress | About $0.02–$0.05/month in cumulative volume cost per additional played season, before backups; public egress expected to be small | $0.15/GB-month and $0.05/GB egress. MLB response downloads are inbound. Verify private networking treatment, confirm real billed egress and measure database CPU/WAL and backup effects separately. |

Use **$0.10–$0.50/month** as an initial incremental working allowance during the season, with low offseason worker usage when most ticks exit without exporting. This excludes existing subscription and database baseline charges, possible plan changes, incremental backup charges and unusually large replays. Treat the estimate as provisional until a week of measured Railway and PostgreSQL usage. Set an email usage alert relative to the existing workload. [Railway service pricing](https://docs.railway.com/pricing/plans) · [Railway bill and included usage](https://docs.railway.com/pricing/understanding-your-bill)

That allowance applies to the finalized worker. With demand in every five-minute bucket for eight hours per day and a single API replica, Phase 6E.2 adds up to **5,760 bulk MLB requests per active 30-day month**. At the same cadence with four eligible unpublished games per check, Phase 6E.3 adds **14,400 requests** including one schedule request per check. With both enhancements active that example is **22,560–24,960 MLB requests per month** including the finalized worker and excluding failure retries. Unvisited buckets make no on-demand calls. The overlay adds no durable fact storage. As an illustration, 2,880 refreshes at 0.25–1 vCPU-second and an additional 1–5 MiB average memory on one API replica would add roughly **$0.02–$0.07/month** for the overlay before warm-request database CPU and public response egress. The estimated memory is a sizing assumption. Measure it under full-scoreboard traffic before adopting the estimate. [Railway container resource rates](https://docs.railway.com/pricing/plans)

## Implementation stages and production rollout

- **6E.1:** The independent finalized worker, V6 and Docker configuration are implemented locally. Complete the image and production compatibility gates before scheduling it.
- **6E.2:** Locally implemented first slice for bulk current-season reads, a shared per-instance TTL, database ownership, stale/stored fallback and Angular refresh/freshness. Rehearse completeness and parity, then measure an actual regular-season game before enabling the backend and frontend flags in sequence. A failure to prove midgame updates leaves the feature off or described only as a current-season check.
- **6E.3:** The active-week overlay is implemented locally, with historical live-to-final and PostgreSQL handoff tests complete. Enable its backend flag before its frontend flag only after the separate active-scoreboard pilot and approval.
- Roll back either enhancement by disabling its own frontend/backend flags. The finalized worker and PostgreSQL read paths keep running. Roll the worker back separately if a finalized import or migration requires recovery.

1. **Local contracts and migration rehearsal.** Restore a fresh post-V5 backup into an isolated database, capture V1–V5 checksums and row fingerprints, and pin both source revisions. Use audited 2026 exports and representative 2027-opening fixtures. Prove unchanged replay, null-versus-zero, doubleheaders, shortened/extended windows, playoffs, suspended/rescheduled games, corrections after the lookback, two-way identities, schedule edits, and interrupted retries. Exercise concurrent worker starts, lost lock connection, shared-lock contention with roster writes and CLI interoperability. Compare all 24 audited weeks and the 812 entries against the full-rebuild path.
2. **Shadow rehearsals.** Build the separate Linux image and validate runtime permissions. Use a private rehearsal worker or isolated local database with replayed datasets. Run several incremental cycles, compare V2 season API and weekly parity, and measure outbound requests, worker CPU/RAM, database writes and WAL, locks, reads, and timestamps. Validate failure receipts, hooks, metrics and operator commands. Check that no process changes existing roster row fingerprints or API response contracts.
3. **Production prerequisites.** Obtain approval, take and restoration-test a fresh backup, record current deployments and flags, and validate V6 compatibility with the current API and Fantrax worker on a restore. Apply the additive migration via the reviewed API/migration deployment during an agreed window. Leave Fantrax settings alone unless rehearsal demonstrates a short migration-only pause is necessary. Keep published weekly/season flags and readers as they are. Confirm health, historical counts, current-season and weekly APIs and private route restrictions.
4. **Manual activation before scheduling.** Build the worker at approved SHAs with private connection variables and cron paused or a no-op start command. Run one production diagnostic dry run after approval, verify no data changes, then perform one supervised apply and an exact replay. Require clear receipts, no stale updates, correct current owners, unaffected Fantrax runs, and results matching independent official samples. Recheck API latency while the worker publishes. Start the cron after approval, review the first week of freshness, costs and conflicts, and repeat the backup restore verification.
5. **Rollback.** Pause only the MLB worker, wait for or safely stop any in-flight run, and keep serving the last committed complete observations. Uncertain commits are resolved by observation/revision IDs and hashes. A bad completed update requires an operator-reviewed corrected new revision using official data. An application rollback uses a rehearsed schema-compatible build. Keep Flyway history and existing data intact. A database restore is separate recovery and requires reconciling all later roster and MLB writes before cutover.

## Phase 6E.1 local rehearsal

Restored the verified post-V5 backup into two isolated PostgreSQL 18.7 databases. Applied V6 to both. Used the audited 2026 MLB box scores in chronological batches to replay preseason, Opening Week, the regular season, the playoffs and an old-game correction. Rebuilt the corrected season independently through the complete V5 import path. All 2,339 games, 69,778 facts, 24 scoring windows and 812 winner rows matched. The comparison included the game attribution, qualification thresholds, category values, player IDs and club metadata. The rebuild and worker copies had identical player and asset identifiers, roster snapshot and entry fingerprints, and season observations. The Opening Week dry run rolled back all 10 staged games. A truncated schedule failed while the last complete revision remained intact. A truncated V2 season response produced a durable `PARTIAL` receipt and preserved all eight season observations and the latest weekly revision. The test suite also covers null versus zero, exact cutoff instants, two-way players, distinct doubleheader IDs, the suspended-game original listing and incomplete box scores.

| Local replay measurement | Result |
| --- | --- |
| Preseason and Opening Week request equivalents | One MLB schedule call before the opener. Twelve MLB calls for ten Opening Week finals, including one schedule and one club-directory call. Each run also made one simulated Fantrax schedule request. |
| Season replay and correction request equivalents | 2,350 MLB calls to build the season across six fixture runs. A later one-box correction used three MLB calls. These requests were counted against replayed responses. |
| Official 2026 dry run | 36 MLB requests and one Fantrax request in 9.4 seconds. The weekly revision and the 751 batting / 868 pitching season observation were unchanged. A separate run held the job lock and the second invocation exited before collection. |
| Official 2027 provisional dry run | One Fantrax request fetched all 26 periods. The worker staged the updated provisional schedule with zero games, deferred season totals and made zero MLB requests. The staged revision rolled back. |
| Time and memory | Approximately 5.1–7.2 seconds end to end per fixture run, including JVM startup. Windows Java peak working set was about 371–462 MiB and Node collector peak RSS was about 143–179 MiB. |
| Durable storage and writes | Approximately 16.5 MiB for weekly facts, games, period revisions, receipts and checkpoints including indexes in the replay database. The two V6 tables occupied about 320 KiB. A 579–590 game batch generated about 5.3–5.6 MiB of cluster WAL. A one-game correction changed one game and generated about 237 KiB WAL including its complete weekly revision and receipt. WAL is a loopback-cluster LSN difference and may include incidental background activity. |

The worker cost allowance above remains provisional. At 60 active-season ticks, a short run and four longer rolling sweeps justify keeping the initial **$0.10–$0.50/month** incremental budget until real worker and database resource usage is measured. Cold-start and replay memory guide the initial pilot sizing. They are not Railway billed memory. [Railway resource prices](https://docs.railway.com/pricing/plans)

### Worker controls

| Setting | Default and use |
| --- | --- |
| `RAILWAY_DOCKERFILE_PATH` | Set to `Dockerfile.mlb-sync` on the independent service only. |
| `MLB_SYNC_MODE` | The container runs `--dry-run` by default. Switch to `--apply` only for the supervised activation. |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Use the private PostgreSQL connection and an MLB writer credential. The role needs Flyway history read access, MLB table write access, and existing-player read and upsert access. Keep Flyway and roster writes with their existing roles. |
| `FANTRAX_API_KEY` | Runtime secret for the MLB schedule request. Keep out of build arguments. |
| `MLB_SYNC_EXPORTER_REF` | Docker build argument with a pinned 40-character ref. The image records it in receipts. |
| `MLB_SYNC_CADENCE`, `MLB_SYNC_TRIGGER` | `auto` checks March–October ticks and only Wednesday in other months. `weekly` restricts checks to Wednesday. `always` allows a supervised one-off run. `off` skips every run. Set the receipt trigger to `cron` on the scheduled service. |
| `MLB_SYNC_SEASON`, `MLB_SYNC_SCHEDULE_ONLY` | Season defaults to the previous MLB year in January–February and the calendar year otherwise. Only the reviewed 2026 and 2027 Fantrax league mappings are enabled. Select the upcoming year to refresh its provisional schedule without querying MLB. Set `MLB_SYNC_SCHEDULE_ONLY=1` to do this explicitly for a season with no game facts. |
| `MLB_SYNC_SEASON_REFRESH_HOURS` | `24` runs once per UTC date after the first successful season export. Other values use an elapsed-hour interval. `MLB_SYNC_FORCE_SEASON=1` bypasses the interval without bypassing coverage and game-state checks. |
| `MLB_SYNC_LOOKBACK_DAYS`, `MLB_SYNC_RECONCILE_LIMIT` | `2` previous dates and `585` oldest unchecked older games once per Wednesday. `MLB_SYNC_FORCE_RECONCILE=1` allows a supervised sweep on another day. |
| `MLB_SYNC_PERIOD_BUDGET`, `MLB_SYNC_SEASON_BUDGET`, `MLB_SYNC_DEADLINE_MINUTES` | `700` period MLB requests, `90` season MLB requests and a shared collection deadline of `25` minutes. For the first read-only pilot, use a small reconciliation limit and verify receipt timing and memory. |

Use the existing reviewed `import-mlb-periods` and `import-mlb-stats` commands for a correction that changes game attribution, drops coverage, or exceeds the normal worker budget. Pause the MLB worker before applying a complete import. Leave cron unset and start with `MLB_SYNC_MODE=--dry-run`. After the isolated image run and approved production dry run, set `MLB_SYNC_MODE=--apply` for one supervised run. Inspect the published IDs and replay before setting the cron to `20 10,19 * * *` UTC. After final reconciliation switch to `20 10 * * 3` UTC and restore the in-season cron before Opening Day. [Railway cron behavior](https://docs.railway.com/cron-jobs)

```powershell
# Point DB_URL at a new loopback V5 clone and apply V6 through the normal migration owner first.
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar sync-mlb --dry-run
java -jar target/fantasybaseball-0.0.1-SNAPSHOT.jar sync-mlb --apply
docker build -f Dockerfile.mlb-sync -t uti-mlb-sync:rehearsal .
```

```sql
SELECT version, checksum, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT season, status, started_at, finished_at, detail->'weeks' AS weeks,
       detail->'seasonTotals' AS season_totals
FROM mlb_sync_run ORDER BY started_at DESC LIMIT 10;
SELECT season, count(*) AS games FROM mlb_period_game GROUP BY season ORDER BY season;
SELECT count(*) FROM mlb_period_game_fact;
SELECT count(*) FROM mlb_stat_observation;
```

Local checks passed for 16 backend tests, four Node collector tests, 93 frontend tests, the frontend script typecheck and the Angular production build. The frontend checkout changed only its roadmap.

The December 16 Linux rehearsal verified the V6 images and private worker role. The Windows rehearsal below verified the role's SQL permissions, the deployed Fantrax code path and the V5 API fallback. Exercise a suspended or postponed real-season game and the first actual 2027 season export. The replay uses official historical data and simulated responses. Validation during an actual regular-season game remains a separate activation gate for each live feature.

## Production rehearsal · December 13, 2026

### Checkpoint and deployed baseline

- GitHub confirmed backend `master` at `bd3cc4cd43e142eb35009e492904d2dca7706ccb` and frontend `redesign` at `b58c6271b1efe005200c58a213695808f29ff036`. Frontend `main` remains at `ea991a6590cccac9dc327ba01034d8eab799318c`.
- Read-only Railway metadata shows both deployed services on V5 source revision `46e89bc78fc0ed818299383a1f23394ee384d1c2`. The API deployment is `f5028380-07f2-4083-b9d7-ce82491d5de7`. The Fantrax deployment is `ae7b3c6c-f08d-4471-aa7e-1e3b4a4b747a`, using `Dockerfile.sync`, `ROSTER_SYNC_MODE=--apply` and exporter `61747fb2bc92b90446b3cea8b35b3421a3c5da0f`.
- Production has `PUBLIC_PLAYER_STATS_ENABLED=true`, `PUBLIC_CATEGORY_LEADERS_ENABLED=true` and `PUBLIC_FANTASY_PERIOD_LEADERS_ENABLED=true`. Both new MLB flags are unset and default to false. Production Angular keeps the two published leaderboard paths enabled and both on-demand options disabled.

### Database and worker results

Restored the post-V5 dump with SHA-256 `de485fd2321855b413360bf3f736a0208bf9ead461bff6fc2cd280a695e0e4c1` to a new PostgreSQL 18.7 loopback database. All existing table fingerprints, including V1–V5 Flyway checksums, matched after V6. The only Flyway change was successful V6 with checksum `763834129`. This backup has 2,374 players, 397 assets, 397 identifiers, five roster snapshots, 1,985 roster entries, eight season observations, 6,054 batting and 6,918 pitching records, 2,339 games, 69,778 player-game facts and 812 weekly winner rows. Capture the current baseline again before a rollout. Fantrax may have added more snapshots since the backup.

The deployed Fantrax Git revision differs from the archived V5 worker build only in documentation. The archived build ran the pinned exporter and recorded roster input under Node 24. Dry run left all counts unchanged. Apply added one snapshot with 397 entries and found zero unresolved identities. Fantrax's V5 Flyway runtime emitted a newer-schema warning and continued. The V5 API also started on V6 and served historical season, Player Details and weekly routes, which verifies an application fallback with the additive schema retained.

The independent MLB worker ran a 585-box reconciliation dry run, a one-game correction dry run and apply, an unchanged replay, a truncated season response with a durable `PARTIAL` receipt, and a successful retry. The correction published one complete weekly revision. Repeating the same correction left game facts and revisions unchanged. The failure and retry both preserved all eight season observations. The sampled combined Java and Node working set peaked at about 542 MiB on the 585-box rehearsal, including about 179 MiB for Node. The local run took about seven seconds. Use 1 GiB of initial Linux pilot headroom and measure the container under real traffic and a production-sized sweep before tightening it.

### API and browser results

The production-profile API and the local Angular build passed four separate Chrome runs: both flags off, season only, week only, and both on. The season flag produced the on-demand response only when enabled. The weekly flag produced freshness information only when enabled in an active window. The active-window test used a synthetic empty scoring period on a separate database clone during December. The previous historical week still returned all 12 cards directly from PostgreSQL, and the browser exercised Refresh stats and desktop and mobile week navigation. Player Details, GET/HEAD, rejected POST, CORS and restricted routes passed. The archived second-inning, seventh-inning and final replay verifies the provisional-to-published handoff and recovery separately from that offseason browser test. Public read-only checks confirmed that production season, weekly schedule, weekly leaders and Player Details routes still returned 200.

### Local Linux rehearsal completed December 16, 2026

Docker Desktop under WSL 2 ran Linux AMD64 images on internal networks with no published ports. Backend 83f3c29 required a Dockerfile.mlb-sync fix to give UID 10001 directory traversal rights. All three application images ran as 10001:10001, read the JAR and wrote temporary files. Both workers used their shell entrypoints and the API used Java. All five exporter files matched the pinned Git blobs by SHA-256.

| Local image | Image ID (SHA-256) |
| --- | --- |
| API | 69f1aa2082fc2746f515cdd19b13eb2eac1e4a899462145c567dbf4e237aedee |
| MLB with directory fix | 2363e039b1cbf2c91e58eb0f44d746372cabd160862f39986a0df88e99736864 |
| Fantrax from recorded deployment 46e89bc | a21b4747924842d473e42213e1107a257c2993262aa1eeb40e054eb8739c9b20 |

Verified the December post-V5 dump SHA-256 above and restored it as a non-superuser owner on PostgreSQL 18.7. The production API applied V6. Counts and sorted JSON row fingerprints matched for all 24 existing application tables. Successful Flyway checksums in order were -1464250745, 872281032, -275925447, 631627511, -453162280 and 763834129. Both new tables started empty. The separate MLB login read 69,778 facts and lacked roster snapshot and entry writes. With the three published flags true and both live flags false, aggregate health was UP. Teams, roster, batting, pitching, periods and both stored leaderboard routes responded successfully. On-demand requests returned no freshness data.

A separate disposable database ran scripts/rehearsal/linux.sh scenarios with synthetic upstream responses. Local Git Bash used LF normalization, Windows bind paths, prebuilt images and equivalent Node assertions for jq. The V5 Fantrax dry run preserved fingerprints and apply added a second 60-entry snapshot. MLB dry run rolled back, apply imported one game, replay was unchanged, correction published one revision and its replay was unchanged. Truncated season data produced PARTIAL and exit 1. Recovery returned UNCHANGED. All other worker exits were 0. Final counts were 586 games, three revisions, six receipts and one season observation. Private actuator access returned 404, weekly POST 405 and HEAD 200.

The 585-game reconciliation dry run plus one new game and season collection peaked at 378,032,128 bytes (360.5 MiB) per memory.peak with a 1 GiB limit and swap disabled. Keep the proposed budget pending real workload measurements. No Railway access or live upstream requests were needed. Production backup, deployment checks, authorization and live-game gates remain separate.

### Linux image gate

Use an isolated Linux x86-64 Docker host or an ephemeral GitHub-hosted Ubuntu runner with no Railway credentials. Build from the backend checkpoint. Use reviewed replay fixtures on a hosted runner. Keep the full database backup on an approved private Linux host if a restore is needed for image-level verification. Use a disposable PostgreSQL 18.7 instance on a private Docker network, with no published database port or connection to Railway. Apply V6 through the API/migration-owner container and launch the worker with its own role. Record image IDs, confirm the running user is UID/GID 10001, exercise writes to the container's temporary directory and verify API health and one-shot worker exit. [GitHub-hosted runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners)

```bash
git switch --detach 2d4d0c81b97b444fd6c2ecd646ba0104ddec5d1c
docker build --platform linux/amd64 -f Dockerfile -t uti-api:2d4d0c8 .
docker build --platform linux/amd64 -f Dockerfile.mlb-sync \
  --build-arg MLB_SYNC_EXPORTER_REF=ea991a6590cccac9dc327ba01034d8eab799318c \
  -t uti-mlb-sync:2d4d0c8 .
git worktree add --detach ../uti-v5-worker-rehearsal 46e89bc78fc0ed818299383a1f23394ee384d1c2
docker build --platform linux/amd64 -f ../uti-v5-worker-rehearsal/Dockerfile.sync \
  --build-arg FANTRAX_EXPORTER_REF=12781d1f07dc17fa4f77d6be8b8bef405ad3f237 \
  -t uti-fantrax-sync:v5-rehearsal ../uti-v5-worker-rehearsal
docker run --rm --entrypoint /bin/sh uti-mlb-sync:2d4d0c8 -c \
  'test "$(id -u):$(id -g)" = 10001:10001 && node --version && test -w /tmp'
```

On that host, first use environment files containing only the private Docker rehearsal database URL and rehearsal credentials. Set the worker's schedule or fixture options separately. With the isolated PostgreSQL already on network `uti-release-lab`, run the API and one-shot MLB dry run as follows. The API env file contains all three existing public flags set to true and both new flags false. Give only the worker outbound provider access. Keep PostgreSQL on the internal network. Wait for API health, verify migration checksums and use the restricted local role from step 3 before launching the worker. For the 2026 retry use `MLB_SYNC_CADENCE=always`, `MLB_SYNC_TRIGGER=manual`, `MLB_SYNC_SEASON=2026`, `MLB_SYNC_MODE=--dry-run`, `MLB_SYNC_FORCE_RECONCILE=1` and `MLB_SYNC_RECONCILE_LIMIT=2` in the worker env file. Keep the runtime key in the calling environment only. Run the worker block once after provider access resumes. Require FANTRAX, 24 periods, a complete season component and identical before/after fingerprints. For the full sweep change only the limit to 585.

```bash
docker run --rm -d --name uti-release-api --network uti-release-lab \
  --env-file api-rehearsal.env -p 127.0.0.1:18080:8080 uti-api:2d4d0c8
curl --fail http://127.0.0.1:18080/actuator/health
worker=$(docker create --log-driver none --memory=1g --memory-swap=1g --network uti-release-lab -e FANTRAX_API_KEY --env-file worker-rehearsal.env uti-mlb-sync:2d4d0c8)
docker network connect bridge "$worker"
docker start -a "$worker"
docker inspect --format '{{.State.ExitCode}} {{.State.OOMKilled}}' "$worker"
docker rm "$worker"
```

### Phase 6E.5 production deployment runbook

**Hold deployment.** Complete the scheduled roster check and live 2026 schedule check at the top of this document. After approval, record a new V5 restore point covering every intervening roster write. Keep automatic deployments off for all services.

Select backend `2d4d0c81b97b444fd6c2ecd646ba0104ddec5d1c` manually for both new builds. Verify each deployment source revision. Leave the Angular release unchanged. Keep the V5 roster worker pinned independently. Require `FANTRAX` schedule provenance with 24 historical and 26 upcoming periods in the local preflight.

The previous Docker build ran 16 tests. A separate offline Linux Maven clean verify passed all 20 with no skips on December 16. PHASE1_TEST_DB_URL, PHASE1_TEST_DB_USER and PHASE1_TEST_DB_PASSWORD selected disposable PostgreSQL 18.7 for DatabaseFoundationTest.migrationImportQueriesAndHttpContract and MlbStatisticsIntegrationTest.importsCorrectsAndReadsWithoutChangingFantasyIdentity and rejectsDuplicateAndMalformedSourceRows. PHASE6E3_REPLAY_DIR supplied the three archived game responses to MlbLivePeriodTest.replaysOfficialYankeesGiantsTimecodes. The fourth check is a replay test. None of these inputs belong in the production build.

#### 1. Freeze writers and verify a fresh backup

Record current deployment IDs, source revisions, flags, cron, last good receipts and image settings. Confirm no auto-deploy triggers and no active imports. Avoid the 13:45 UTC Fantrax run or pause its schedule under approval and wait for completion. Keep writes stopped through the migration comparison. Use a private operator shell with PostgreSQL 18 tools, protected libpq service definitions for production and a separate disposable PostgreSQL 18.7 host, and a protected password file. Define dbname, host, port, user and TLS settings in each service and unset conflicting PG environment overrides. The restore service must point to a new empty database owned by its non-superuser login. Check both targets before restoring. The pre-recovery dump is historical evidence only. Keep the directory outside Git and persist an encrypted copy privately.

Save this as baseline.sql in the protected directory. It hashes all pre-V6 public tables and checks V1–V5 separately.

```sql
SET TIME ZONE 'UTC';
SELECT format('SELECT %L, count(*), md5(string_agg(md5(to_jsonb(t)::text),'','' ORDER BY md5(to_jsonb(t)::text))) FROM public.%I t',tablename,tablename)
FROM pg_tables WHERE schemaname='public'
AND tablename NOT IN ('flyway_schema_history','mlb_sync_run','mlb_game_sync_state')
ORDER BY tablename
\gexec
SELECT version,checksum,success FROM flyway_schema_history WHERE version::int <= 5 ORDER BY installed_rank;
```

```bash
set -euo pipefail
umask 077
stamp=$(date -u +%Y%m%dT%H%M%SZ)
mkdir "$stamp"
cd "$stamp"
prod() { PGSERVICE=uti_prod psql -XqAt -v ON_ERROR_STOP=1 "$@"; }
clone() { PGSERVICE=uti_restore psql -XqAt -v ON_ERROR_STOP=1 "$@"; }
prod -c 'SELECT current_database(),current_user,inet_server_addr(),version()'
clone -c 'SELECT current_database(),current_user,inet_server_addr(),version()'
test "$(clone -c 'SHOW server_version_num')" = 180007
test "$(clone -c "SELECT count(*) FROM pg_tables WHERE schemaname='public'")" = 0
prod -c 'SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank'
# Stop unless the five successful rows match the December checksums above.
prod -f ../baseline.sql > before.txt
PGSERVICE=uti_prod pg_dump -Fc --no-owner --no-privileges -f pre-v6.dump
sha256sum pre-v6.dump > pre-v6.sha256
# After private transfer, check against the independently saved digest.
sha256sum -c pre-v6.sha256
PGSERVICE=uti_restore pg_restore --exit-on-error --no-owner --no-privileges -d 'service=uti_restore' pre-v6.dump
clone -f ../baseline.sql > restored.txt
diff -u before.txt restored.txt
```

Stop on any mismatch. Compare the live counts with the fresh dump. The historical December counts are illustrative.

#### 2. Configure services and deploy only the API first



| Service | Configuration for an approved offseason rollout |
| --- | --- |
| `uti-fantasy-baseball-backend` | Root `Dockerfile`. Deploy exact reviewed SHA manually with automatic deploy disabled. Set `SPRING_PROFILES_ACTIVE=production`, retain the existing private `DB_URL`, `DB_USER`, `DB_PASSWORD` and `PUBLIC_FRONTEND_ORIGIN=https://utifantasybaseball.com`. Keep all three published API flags at `true`. Set `MLB_ON_DEMAND_CATEGORY_LEADERS_ENABLED=false` and `MLB_LIVE_PERIOD_LEADERS_ENABLED=false`. |
| `fantrax-roster-sync` | Retain the recovered V5 image and runtime `FANTRAX_API_KEY`, `RAILWAY_DOCKERFILE_PATH=Dockerfile.sync`, `FANTRAX_EXPORTER_REF=12781d1f07dc17fa4f77d6be8b8bef405ad3f237` and `ROSTER_SYNC_MODE=--apply`. Retain its private variables and `45 13 * * *` UTC schedule. Stage the API migration away from this cron window. |
| `mlb-statistics-sync` | Backend repository root, runtime secret `FANTRAX_API_KEY`, `RAILWAY_DOCKERFILE_PATH=Dockerfile.mlb-sync`, `MLB_SYNC_EXPORTER_REF=ea991a6590cccac9dc327ba01034d8eab799318c`, `SPRING_PROFILES_ACTIVE=production`, private `DB_URL=jdbc:postgresql://<private-postgres>:5432/<database>?sslmode=require`, `DB_USER=uti_mlb_sync` and its own secret `DB_PASSWORD`. One replica, 1 GiB memory, restart policy Never, no domain, no HTTP health check and the default entrypoint. Start without cron in `MLB_SYNC_MODE=--dry-run`. |

Set PUBLIC_PLAYER_STATS_ENABLED, PUBLIC_CATEGORY_LEADERS_ENABLED and PUBLIC_FANTASY_PERIOD_LEADERS_ENABLED to true. Retain the API health check /actuator/health with 300 seconds timeout. Wait for Flyway and Hibernate validation. Run these checks before creating the worker or resuming writers.

```bash
prod -f ../baseline.sql > after.txt
diff -u before.txt after.txt
prod -c 'SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank'
test "$(prod -c "SELECT checksum FROM flyway_schema_history WHERE version='6' AND success")" = 763834129
test "$(prod -c 'SELECT (SELECT count(*) FROM mlb_sync_run)+(SELECT count(*) FROM mlb_game_sync_state)')" = 0
api=https://api.utifantasybaseball.com
curl -fsS "$api/actuator/health" | jq -e '.status=="UP"'
for route in 'teams?season=2027' 'player-stats/batting?season=2026&mlbId=660271&size=1' 'player-stats/pitching?season=2026&mlbId=660271&size=1' 'fantasy-periods?season=2026' 'category-leaders?season=2026&onDemand=true' 'fantasy-period-leaders?season=2026&period=1&onDemand=true'; do
  curl -fsS "$api/api/v1/$route" | jq -e 'if type=="array" then length>0 else .freshness==null and ((.leaders // .periods // .players)|length>0) end'
done
team=$(curl -fsS "$api/api/v1/teams?season=2027" | jq -er '.[0].id')
curl -fsS "$api/api/v1/teams/$team/roster?season=2027" -o /dev/null
curl -fsSI -H 'Origin: https://utifantasybaseball.com' "$api/api/v1/fantasy-periods?season=2026"
curl -sS -o /dev/null -w '%{http_code}\n' "$api/actuator/env" # 404
curl -sS -X POST -o /dev/null -w '%{http_code}\n' "$api/api/v1/fantasy-period-leaders?season=2026&period=1" # 405
```

Require exactly six successful migrations, unchanged historical results and the expected allowed origin. Restore the original Fantrax cron if paused. Check the next V5 run using the query below. A newer-schema warning is expected. Require exit 0, IMPORTED or UNCHANGED, plausible team and entry counts, stable asset IDs and old snapshots, and no new unresolved identities. Stop on provider errors or validation failures.

#### 3. Provision the private MLB login

Prepare the worker role after V6 and before the first run. Use the approved credential process and store the prompted password only in the private worker secret. The local role rehearsal used the following table privileges with no roster write access. The API role remains the migration owner. The worker uses V6 directly with Flyway disabled.

```sql
-- In private psql as an authorized role administrator, for a new login only
CREATE ROLE uti_mlb_sync LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
\password uti_mlb_sync
SELECT format('GRANT CONNECT ON DATABASE %I TO uti_mlb_sync',current_database())
\gexec
GRANT USAGE ON SCHEMA public TO uti_mlb_sync;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO uti_mlb_sync;
GRANT INSERT(id, season, status, detail), UPDATE(finished_at,status,detail) ON mlb_sync_run TO uti_mlb_sync;
GRANT INSERT, UPDATE(checked_at) ON mlb_game_sync_state TO uti_mlb_sync;
GRANT INSERT ON mlb_period_revision, mlb_scoring_period, mlb_period_game,
    mlb_period_game_fact, mlb_period_leader TO uti_mlb_sync;
GRANT UPDATE(game_count,minimum_ab,minimum_outs) ON mlb_scoring_period TO uti_mlb_sync;
GRANT DELETE ON mlb_period_game TO uti_mlb_sync;
GRANT INSERT ON mlb_stat_observation, mlb_observation_club, mlb_batting_total,
    mlb_pitching_total, mlb_batting_club, mlb_pitching_club TO uti_mlb_sync;
GRANT UPDATE ON mlb_batting_total, mlb_pitching_total TO uti_mlb_sync;
GRANT INSERT(mlb_id,display_name), UPDATE(mlb_id) ON player TO uti_mlb_sync;
SELECT has_table_privilege('uti_mlb_sync','roster_snapshot','INSERT,UPDATE,DELETE');
```

#### 4. Supervised commissioning

Run the following verification queries before and after each invocation. Check the role flags are false and both roster tables deny writes. Run the receipt query for Fantrax before V6 as well.

```sql
SELECT started_at,finished_at,status,snapshot_id,team_count,entry_count,unresolved_count,source_observed_at
FROM roster_sync_run ORDER BY started_at DESC LIMIT 5;
SELECT rolsuper,rolcreatedb,rolcreaterole,rolreplication,rolbypassrls FROM pg_roles WHERE rolname='uti_mlb_sync';
SELECT has_table_privilege('uti_mlb_sync','roster_entry','INSERT,UPDATE,DELETE');
SELECT id,season,started_at,finished_at,status,detail->'weeks',detail->'seasonTotals',detail->>'seasonCheck',detail->'weeksMetrics'->>'scheduleSource' AS schedule_source
FROM mlb_sync_run ORDER BY started_at DESC LIMIT 10;
SELECT season,count(*),max(checked_at) FROM mlb_game_sync_state GROUP BY season;
SELECT season,id,observed_at,content_hash FROM mlb_period_revision ORDER BY imported_at DESC LIMIT 5;
SELECT season,id,observed_at,content_hash FROM mlb_stat_observation ORDER BY imported_at DESC LIMIT 5;
SELECT season,count(*) FROM mlb_period_game GROUP BY season;
SELECT count(*) FROM mlb_period_game_fact;
SELECT count(*) FROM mlb_period_leader;
```

Create the private worker with a 1 GiB budget and no schedule. Set all variables before its first deploy. The first launch counts as the dry run. Use MLB_SYNC_CADENCE=always, MLB_SYNC_TRIGGER=manual, MLB_SYNC_SEASON=2026, MLB_SYNC_RECONCILE_LIMIT=2 and MLB_SYNC_FORCE_RECONCILE=1 for the December pilot. The limit covers rotating checks only. Retain the image defaults for Node and collector paths. These are equivalent one-shot commands inside the private worker image with those variables set. Use one launch method only. Never run them in the API service.

```sh
MLB_SYNC_MODE=--dry-run /bin/sh /app/run-mlb-sync.sh
# Stop and review before authorizing a single apply.
MLB_SYNC_MODE=--apply /bin/sh /app/run-mlb-sync.sh
# After reviewing the receipt, repeat once against unchanged inputs.
MLB_SYNC_MODE=--apply /bin/sh /app/run-mlb-sync.sh
```

For Railway use the default entrypoint and set MLB_SYNC_MODE per step. Count any launch triggered by a settings deployment. Wait for exit before continuing. Require a structured dry-run receipt, exit 0 and unchanged fingerprints. Inspect weeksMetrics.scheduleSource=FANTRAX, both component results, period count and exporterRef. A rate-limited HTTP 200 can yield STORED with exit 0. Stop there and retry after the provider window clears. Do not schedule on that evidence. Compare baseline.sql immediately before and after dry run with only flyway_schema_history excluded so both V6 tables are covered. Avoid concurrent Fantrax runs. Compare proposed changes with official samples. For apply require IMPORTED or UNCHANGED and a durable receipt. On identical data require UNCHANGED with stable content hashes and revision and observation IDs. Checkpoint timestamps and receipt counts may advance. Investigate newly discovered corrections before scheduling. A skipped run does not validate the rollout. For PARTIAL or FAILED, stop scheduling, inspect committed components and provider errors, resolve the cause, then retry once under supervision. Check API latency, roster integrity and memory during publication.

#### 5. Schedule only after acceptance

After confirming a durable successful apply and an idempotent replay, keep MLB_SYNC_MODE=--apply, set MLB_SYNC_TRIGGER=cron and remove the manual season, force and limit overrides. Keep default 585-game reconciliation, two-day lookback and 24-hour season refresh. Use one UTC schedule at a time.

| Window | MLB_SYNC_CADENCE | Railway cron |
| --- | --- | --- |
| Offseason Wednesday | weekly | `20 10 * * 3` |
| Regular season | auto | `20 10,19 * * *` |

Switch before Opening Day. Verify the next scheduled exit, receipt and season. Repeat the backup procedure with post-v6 filenames and another empty restore target. Include all public tables in the fingerprint script by excluding only flyway_schema_history and compare the entire migration history including V6. Preserve both verified backups and deployment IDs privately.

#### 6. Rollback

On migration, health or fingerprint failure, keep writers paused and inspect Flyway history. Do not repair checksums or drop tables. Pause the MLB cron and prevent new launches, then drain any active run. Revert the API to the recorded last healthy deployment (December baseline f5028380-07f2-4083-b9d7-ce82491d5de7) with its original variables. Keep successful additive V6 in place. Repeat health, published-route, fingerprint and Fantrax checks before resuming unaffected jobs. For a worker-only failure leave the healthy API serving finalized data. Keep the authenticated V5 roster image in place. Do not revert its exporter to the unauthenticated pin. If roster compatibility fails, suspend that cron, record its receipt and investigate without rerunning blindly. Restore into a separate database only after recovery approval and reconcile subsequent writes before any cutover.

### Offseason and regular-season release gates

After Fantrax recovery and release approval, V6, the API with its on-demand flags disabled, and the finalized worker's supervised offseason rollout can proceed independently of a live game. Angular can continue serving the existing V5/V6 routes with its new flags off. An offseason worker rehearsal can validate schedule refresh, official archival fixtures and reconciliation without implying in-game freshness.

Phase 6E.2 needs a real regular-season game with an identifiable stat event confirmed in both bulk endpoints before Final. Phase 6E.3 needs a full active scoreboard with real live boxes, a newly final game and the worker's publication handoff. Confirm provider lag, cache coalescing and fallback, role-specific owners, browser rendering and measured Railway resource usage. Enable each backend feature separately in an approved pilot before even considering its corresponding frontend flag. Keep either feature disabled if its own pilot fails.

For rollback, disable the affected on-demand flag and keep serving finalized data. Pause the MLB cron independently and wait for an in-flight run to exit before bringing up another writer. If the API release needs reverting, restore the recorded V5 API deployment after verifying the V6 schema and keep the published weekly/season flags enabled. Retain V6 history, finalized observations and existing Fantrax roster data. Compare receipts and committed observation/revision IDs before retrying a partial or interrupted job. Restore a backup only for approved data recovery into a separate database after reconciling all later roster and MLB writes.
