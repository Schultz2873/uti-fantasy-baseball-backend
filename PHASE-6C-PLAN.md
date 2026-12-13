# Phase 6C · PostgreSQL Home category leaders

## Legacy contract

Home requests MLB regular-season totals for sport 1 with the all-player pool. January through March show the preceding MLB season, and April through December show the current year. Home ranks all MLB players regardless of fantasy ownership. This MLB season is independent of the latest UTI fantasy roster season.

| Card | Source fields and calculation | Qualification | Display |
| --- | --- | --- | --- |
| R | Hitting `runs`, highest | None | Integer |
| HR | Hitting `homeRuns`, highest | None | Integer |
| RBI | Hitting `rbi`, highest | None | Integer |
| K | Pitching `strikeOuts`, highest | None | Integer |
| ERA | MLB pitching `era`, lowest. Earned runs × 27 ÷ outs | 120 outs | Two decimals |
| SV+H | Pitching `saves + holds − blownSaves`, highest | None | Integer |
| NSB | Hitting `stolenBases − caughtStealing`, highest | None | Integer |
| AVG | MLB hitting `avg`, highest. Hits ÷ at-bats | 100 at-bats | Three decimals, leading zero omitted |
| TB | Hitting `totalBases`, highest | None | Integer |
| BB | Hitting `baseOnBalls`, highest | None | Integer |
| WHIP | MLB pitching `whip`, lowest. (Walks + hits) × 3 ÷ outs | 120 outs | Three decimals, including a trailing zero when the feed supplies two places |
| BAA | MLB pitching `avg`, lowest. Hits allowed ÷ opponent at-bats | 120 outs | Three decimals, leading zero omitted |

The legacy sorter retains all splits within 0.000001 of the best source value, preserving input order for ties before applying display formatting. Preserve source rate precision and source row order. Before Phase 6C, the legacy NSB and SV+H formulas fell back to zero for missing components. Both the database calculation and the retained fallback now require every component and exclude incomplete values. The reviewed source has those components populated. An empty category has no winner.

The legacy display uses an MLB team-ID-to-label map and falls back to the split's club name. Club ID 133 displays as ATH in all legacy seasons, even when the historical provider abbreviation is OAK. Store the provider's season-specific club abbreviation and preserve the legacy label in the Home adapter. Keep the MLB league-wide display club distinct from the set of clubs the player appeared for.

The legacy browser lookup uses the static `FANTASY_OWNERS` map. It strips accents, punctuation, generational and trailing -H/-P suffixes, and has a Jacob/Jake Latz alias. This can collapse two-way fantasy assets. Database ownership uses MLB ID plus role on a single latest UTI roster snapshot, so owner differences need to be reconciled against the actual roster and snapshot date. Missing owners remain unavailable.

## Discovery and proposed V4

| Season | Hitting | Pitching | Clubs | Missing requested fields in applicable group |
| --- | ---: | ---: | ---: | ---: |
| 2023 | 769 | 863 | 30 | 0 |
| 2024 | 742 | 855 | 30 | 0 |
| 2025 | 765 | 873 | 30 | 0 |
| 2026 | 751 | 868 | 30 | 0 |

The standard feed supplied hitting `hitByPitch`, `sacFlies`, `doubles` and `triples`, pitching `holds`, and an MLB display club ID on every split. The season club directory supplies the abbreviations separately. Club-filtered `season` requests supply club-only splits. The collector uses an explicit single-team bulk result or player-level `yearByYear` evidence when the club feed reports fewer affiliations than the bulk season total. For example, Mason Miller's 2025 year-by-year response supplies ATH and SD, with 115 and 70 pitching outs, in addition to the 185-out combined line. Michael Kopech's 2024 and Shelby Miller's 2025 zero-PA batting totals retain the display club with no club-level batting record. Membership records are separate from totals and do not encode a trade chronology. [MLB season totals](https://statsapi.mlb.com/api/v1/stats?stats=season&group=pitching&season=2025&playerPool=ALL&sportIds=1&gameType=R&limit=10000) · [MLB club directory](https://statsapi.mlb.com/api/v1/teams?sportId=1&season=2025) · [Mason Miller's 2025 club splits](https://statsapi.mlb.com/api/v1/people/695243/stats?stats=yearByYear&group=pitching&gameType=R&sportIds=1)

V4 adds nullable fields to the season facts, including provider rates and row order, and records the export version on each observation. Per-observation club metadata and role-specific club membership retain historical labels and club participation. The existing season total primary keys remain the sole source for leaderboard counts. Version 1 imports continue to work and retain the original hash representation. Version 2 exports carry the expanded facts, display club and verified club sets. Leaderboards require a version 2 observation. A later version 1 import must not supersede an expanded observation.

## Local backfill and parity

Export each season with `node scripts/player-values/update-mlb-stat-values.mjs --export-season-v2 <year> <output.json>` in the frontend checkout. Point the backend's `DB_URL`, `DB_USER` and `DB_PASSWORD` at a separate verified post-V3 restore. Use the existing `import-mlb-stats <output.json> --dry-run` CLI before `--apply`. Flyway runs on CLI startup, including dry runs. Only use the disposable development target.

The isolated PostgreSQL 18.7 rehearsal applied V4 over the restored V3 history, retaining the original checksums and all four V1 observations. Dry runs and apply passed for 2023–2026. The 2026 replay returned `UNCHANGED` with the same observation ID. Six before-and-after fingerprints matched for roster-linked player identities, assets, provider identifiers, snapshots, snapshot teams and entries. No 2022 statistics were imported.

| MLB season | Cards matching legacy | Leader rows checked, including ties | API payload |
| --- | ---: | ---: | ---: |
| 2023 | 12/12 | 13 | 2,717 bytes |
| 2024 | 12/12 | 12 | 2,602 bytes |
| 2025 | 12/12 | 12 | 2,632 bytes |
| 2026 | 12/12 | 13 | 2,748 bytes |

All 48 cards matched the legacy calculation for values, ordered MLB IDs, ties and MLB display labels. This includes the 2023 SV+H tie, the 2026 HR tie and the 2026 SV+H value of 40. The database's 50 owner results matched an independent roster-endpoint lookup by MLB ID and fantasy role. The older name-based file presented two of these leader rows as available: Devin Williams (2023 BAA) and Brandyn Garcia (2026 WHIP). The latest verified 2027 roster assigns them to This Is Mizerable and Goodyear Gila Monsters, respectively. These are source-date and identity differences, not formula changes.

The 2026 `EXPLAIN (ANALYZE, BUFFERS)` read 751 batting and 868 pitching facts from one observation, ranked 7,864 eligible category entries, used an in-memory sort of about 793 KiB, and returned 13 winners in about 8.3 ms of execution on the local restore. The ownership joins use existing asset-role and snapshot-asset indexes. This is a local sample, not a production latency estimate.

## API and activation

The read route is `GET /api/v1/category-leaders?season=2026`. Its production GET/HEAD allowlist entry is controlled by `PUBLIC_CATEGORY_LEADERS_ENABLED`, disabled by default and independent of Player Details. The response identifies the one statistics observation and the separate UTI roster observation. Seasons without a version 2 observation return no database leaders. Home falls back to both legacy groups together when the database response fails or is incomplete. The prepared Angular production release activates the database client and retains the legacy loader for fallback.

## December 13, 2026 frontend release checkpoint

Production V4 and the historical backfill were completed before frontend publication. The operator recorded 2,374 players, 397 assets, 397 identifiers, 4 roster snapshots with 1,588 entries, and 8 MLB observations with 6,054 batting and 6,918 pitching records. The worker is back in `--apply`. Both production statistics flags are enabled.

The four live public leaderboards matched the audited V2 observation IDs, card values, player IDs, tie order, and club metadata. All 50 role-specific owners matched 2027 roster snapshot `a3ce8d62-e7f5-4411-b3d5-5b2645a8c699`, observed December 13. No owner changed from the audited responses. The public API returns `400` for 2022 under its minimum-season validation. The frontend skips both leader sources for seasons before 2023. The historical archive continues to show final standings for 2022.

The release configuration sets `homeCategoryLeaders: true` in `src/shared/league-api/league-api-config.production.ts` and uses `https://api.utifantasybaseball.com/api/v1`. All 91 frontend tests and the Angular production build passed. Local Chrome served that build under the site origin and sent real HTTPS requests to the production API. Home, Team, Trade Analyzer, MLB Top 100 and the 2022 and 2023 standings archives passed. The redesigned 760px modal passed desktop and narrow-phone checks, including advanced stats, season history, source date, single-role panels, separate two-way assets and keyboard focus. A separate simulated leaderboard failure exercised the whole legacy fallback in the production build. Tests cover incomplete responses and confirm that 2022 requests neither leader source.

The reviewed frontend is on `redesign` and awaits publication through GitHub Desktop. The Pages workflow publishes from `main`. After the reviewed release reaches `main`, verify the Pages run and the production smoke checks in steps 10 and 11. The frontend flag remains the rollback switch for the Home data source.

Verification passed all 13 backend tests, 90 frontend tests and the Angular production build. A local Chrome run rendered the database-backed Home cards, checked tie navigation and role-specific ownership, then simulated an API failure and verified the full legacy fallback.

## Final deployment rehearsal

Read-only Railway deployment metadata identified worker deployment `475e99d0-9270-4903-97d1-decdacc5966d` at backend commit `e5287f465c5b92aea9ea77209920db132afdb7c5`, with image digest `sha256:1b371efc327aece98f81fc9d1d787822d26ba904ecd2c84b878604c9b66da8cc`. Its build record confirms `FANTRAX_EXPORTER_REF=61747fb2bc92b90446b3cea8b35b3421a3c5da0f`. The recorded API baseline is commit `193d4cd32008b9d410d432be4e9173496fe7aff8`, deployment `8537e2f1-0468-42da-b818-da5a00e9f409`.

The separate PostgreSQL 18.7 database `uti_phase6c_rehearsal` started from the verified post-V3 dump. The V3 and V4 worker JARs ran their checked-in entrypoints with local path substitutions and the exact pinned exporter files. Upstream HTTP responses replayed the backup's latest 10-team, 397-entry roster. This exercised both exporters and worker transactions without depending on live Fantrax credentials. It used local Java, Node and Git Bash. The production Linux image, startup permissions and live source availability remain deployment checks.

- Both workers completed a dry run with no committed snapshot, receipt, or identity change. Each committed run added 397 entries and one snapshot. The rehearsal ended with 5 snapshots, 1,985 roster entries and 5 receipts. Existing player rows, assets, Fantrax identifiers and all three original snapshots and their rows matched the restore.
- The V3 worker warned that the database was newer than its V3 migration set, then completed with Flyway validation enabled. This is evidence for this V4 migration and this worker revision. Keep the V4 worker as the normal production target.
- Fresh V2 exports and all four rollback-only imports passed before any statistics apply. The V4 roster run and 2026 stats import both waited on the shared identity advisory lock, then both committed. All four V3 observations and their provenance matched the baseline. The 2026 replay returned `UNCHANGED` with the same observation UUID. Mason Miller's 2025 data retained one 185-out season total and two club memberships. There were no 2022 observations.
- Phase 6A reads for Ohtani passed on V3, immediately after V4, and after backfill. The 2026 output remained 30 HR and 257 pitching outs, and 2024 pitching stayed unavailable. All 48 leader cards and 50 role-specific owner rows matched the repeated checks.
- The local production-profile HTTP rehearsal verified `404` with the flag unset, `200` for enabled GET and HEAD, permitted CORS preflight, `403` for a disallowed origin, `400` for invalid seasons, and `405` for unsupported methods on the enabled path. Import and private Actuator paths stayed closed. A response missing an expected category, winner list, or observation falls back to both legacy feeds together.
- Every imported hitting row had the four new raw counting fields and every pitching row had holds and a display club ID. The repeat 2026 query took about 8.7 ms of execution with a 793 KiB in-memory sort and returned 13 winners. The four API responses ranged from 2,602 to 2,748 bytes. The separate local post-V4 dump restored successfully and matched ten table fingerprints, including Flyway, player identities, roster entries, both fact tables, club memberships and observation provenance.
- The combined frontend passed 90 tests and the production build. Chrome against the restored post-V4 database verified Home with a complete response, an HTTP failure and a truncated response. The same build verified the Player Details modal at desktop and phone widths, including the close control, keyboard tabs, focus return, source dates, single-role panels and two-way season history.

## Production rollout after approval

Keep API and worker auto-deploy disabled. Record the approved V4 backend SHA, frontend SHA, previous API and worker deployment IDs, current Pages deployment SHA, exporter pin, and active flags. Perform the window outside the normal worker run at 13:45 UTC. Only the approved release operator should execute these steps.

1. **Take and restore a fresh pre-V4 backup.** Create a Railway volume backup and wait for completion. Create a protected logical dump via private PostgreSQL SSH. Restore the dump into a newly named, isolated PostgreSQL 18.7 database. Check V1–V3 success and checksums and run the integrity queries below. Record the backup IDs, SHA-256 and restore results.
2. **Pause roster writes.** Wait for any in-flight run to finish. In `fantrax-roster-sync → Settings → Deploy`, deploy a temporary `/bin/true` Start Command override and retain the `45 13 * * *` schedule. Verify the override is active and that the latest run is finished. If the worker committed a roster after the backup checkpoint, take and verify a new backup with writes paused.
3. **Deploy the V4 API with leaders disabled.** Manually deploy the approved backend SHA using `Dockerfile`. Keep `DB_URL` on the current private JDBC endpoint with `sslmode=require`, `DB_USER` and `DB_PASSWORD` in Railway Variables, `SPRING_PROFILES_ACTIVE=production`, and `PUBLIC_PLAYER_STATS_ENABLED=true`. Keep the configured `PUBLIC_FRONTEND_ORIGIN` and set `PUBLIC_CATEGORY_LEADERS_ENABLED=false`. Wait for aggregate health and a successful V4 startup. Both Phase 6A routes must still read V3 observations, and the leaderboard must return `404`.
4. **Check V4 integrity.** Compare the SQL output below with the pre-V4 checkpoint. Require Flyway V1–V4 success and the same V1–V3 checksums. Confirm the original player and asset mappings, identifiers, roster snapshots and observation IDs/hashes. Allow timestamps and counts to vary only where a separately recorded legitimate change explains them.
5. **Deploy the updated worker.** Deploy the same approved V4 backend SHA to `fantrax-roster-sync` with `RAILWAY_DOCKERFILE_PATH=Dockerfile.sync`, the exact exporter pin, and the existing private database and Fantrax variables. Set `ROSTER_SYNC_MODE=--dry-run` but keep the no-op override active. Verify the image build includes its UID/GID 10001 and read-permission checks.
6. **Export and backfill 2023–2026.** Use the commands below to stage the expanded exports over SSH, check SHA-256, dry-run all four, and apply only after every dry run passes. Require the expected rows per season, a latest V2 observation for each, zero 2022 observations, unchanged roster fingerprints and an idempotent 2026 replay. Retain the original V1 observations from V3.
7. **Repeat parity before granting public access.** Run the V4 query against one V2 observation and the latest UTI snapshot over private access, or start a loopback-only V4 API within the approved private environment using the same JAR and `PUBLIC_CATEGORY_LEADERS_ENABLED=true` for that private process only. Compare all 12 Home categories for each season with fresh legacy MLB captures and independently compare each owner by MLB ID and asset role. Require the same displayed values, IDs, tie order and club labels. Review new provider corrections and roster moves with their observation dates.
8. **Restore Fantrax synchronization.** Remove the override and keep `ROSTER_SYNC_MODE=--dry-run` for one manually triggered worker run. Confirm the rollback message and no snapshot or receipt changes. Switch to `--apply`, deploy the variables, and trigger once outside the scheduled window. Verify its receipt and latest 2027 roster. Leave the existing cron schedule in place.
9. **Enable and verify the leaderboard route.** Set `PUBLIC_CATEGORY_LEADERS_ENABLED=true` on the API service only, deploy the variable change for the reviewed revision and rerun the HTTP checks below. Check aggregate health, both Phase 6A endpoints, all four leaderboard seasons, restricted paths and a foreign Origin.
10. **Publish Angular.** In the approved frontend release, switch `homeCategoryLeaders: true` in `src/shared/league-api/league-api-config.production.ts`. Run `npm.cmd ci`, `npm.cmd test` and `npm.cmd run build` on that exact revision. Keep it off `main` until step 9 passes. The Pages workflow publishes `main` on pushes and eligible scheduled refreshes. Verify Pages published the intended revision, including the approved Player Details modal.
11. **Verify production after publication.** Check Home leaders and tie rotation, club and owner labels, desktop/mobile Player Details, season history, source date, Escape and focus return. Check the next normal worker receipt and dashboard timings. Confirm 2022 still has standings only, the Trade Analyzer follows its original source, and restricted endpoints stay closed.
12. **Take and restore a post-V4 backup.** Take a new volume backup and protected logical dump after verification and a successful normal roster run. Restore into a separate PostgreSQL 18.7 database and compare V1–V4 history, all eight expected observation records, latest V2 counts, roster snapshots, identifiers and representative API reads. Record both verified backup references and the deployment SHAs.

### Release commands and expected results

Use a PostgreSQL SSH shell with credentials already supplied by the service. Keep the database private and record hashes without publishing dumps or credentials.

```sh
umask 077
backup="/tmp/uti-pre-v4-$(date -u +%Y%m%dT%H%M%SZ).dump"
PGSSLMODE=require pg_dump -h 127.0.0.1 -p "$PGPORT" -U "$PGUSER" -d "$PGDATABASE" -Fc -f "$backup" || exit 1
sha256sum "$backup"
printf '%s\n' "$backup"
```

Use the PostgreSQL service instance ID from Railway SSH and a protected local destination. Use a distinct verification database for each dump. Repeat the dump command with a `uti-post-v4` filename in step 12.

```powershell
$pg = 'C:\Program Files\PostgreSQL\18\bin'
$pgInstance = '<Postgres SSH instance ID>@ssh.railway.com'
$backup = '<protected local directory>\uti-pre-v4.dump'
scp "${pgInstance}:<returned remote dump path>" $backup
Get-FileHash -Algorithm SHA256 $backup
& "$pg\createdb.exe" -h 127.0.0.1 -p 5433 -U postgres uti_pre_v4_restore_check
& "$pg\pg_restore.exe" -h 127.0.0.1 -p 5433 -U postgres --single-transaction --exit-on-error --no-owner --no-privileges -d uti_pre_v4_restore_check $backup
```

Use the following read-only checks through approved private access during the release and against both verification restores. Retain the operator-only output and the identity fingerprint from [the Phase 5 runbook](PHASE-5-DEPLOYMENT.md).

```sql
SELECT version, checksum, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT (SELECT count(*) FROM player) AS players,
       (SELECT count(*) FROM player_asset) AS assets,
       (SELECT count(*) FROM player_asset_identifier) AS identifiers,
       (SELECT count(*) FROM roster_snapshot) AS snapshots,
       (SELECT count(*) FROM roster_entry) AS entries;
SELECT id, season, observed_at, imported_at, source, content_hash, batting_count, pitching_count
FROM mlb_stat_observation ORDER BY season, observed_at;
-- After V4 only
SELECT season, export_version, batting_count, pitching_count
FROM mlb_stat_observation ORDER BY season, observed_at;
SELECT count(*) FROM mlb_stat_observation WHERE season = 2022;
SELECT o.season, count(*) AS batting_rows, count(b.hit_by_pitch) AS hbp,
       count(b.sacrifice_flies) AS sf, count(b.doubles) AS doubles, count(b.triples) AS triples
FROM mlb_stat_observation o JOIN mlb_batting_total b ON b.observation_id = o.id
WHERE o.export_version = 2 GROUP BY o.season ORDER BY o.season;
SELECT o.season, count(*) AS pitching_rows, count(p.holds) AS holds,
       count(p.display_club_id) AS clubs
FROM mlb_stat_observation o JOIN mlb_pitching_total p ON p.observation_id = o.id
WHERE o.export_version = 2 GROUP BY o.season ORDER BY o.season;
```

V1–V3 checksums in the reviewed backup were `-1464250745`, `872281032`, and `-275925447`. The reviewed V4 checksum is `631627511`. The pre-V4 backup contained 2,374 players, 397 assets, 397 identifiers, 3 snapshots, 1,191 roster entries and four observations with 3,027 batting and 3,459 pitching rows. Capture fresh production counts before migration. The V2 backfill adds four observations and, at the reviewed source counts above, another 3,027 batting and 3,459 pitching rows. It changes no roster counts. Each later complete roster commit contributes one snapshot and its observed entry count. Review a count difference against the captured source and never edit an export to reach an expected number.

Run from the frontend checkout for the approved export and transfer:

```powershell
$statsDir = '<protected local staging directory>'
$apiSsh = '<API SSH instance ID>@ssh.railway.com'
ssh $apiSsh 'mkdir -m 700 /tmp/uti-phase6c-import'
if ($LASTEXITCODE -ne 0) { throw 'Staging directory setup failed' }
foreach ($year in 2023..2026) {
  $file = Join-Path $statsDir "mlb-$year.json"
  node scripts/player-values/update-mlb-stat-values.mjs --export-season-v2 $year $file
  if ($LASTEXITCODE -ne 0) { throw "Export failed for $year" }
  Get-FileHash -Algorithm SHA256 $file
  scp $file "${apiSsh}:/tmp/uti-phase6c-import/"
  if ($LASTEXITCODE -ne 0) { throw "Transfer failed for $year" }
}
ssh $apiSsh
```

In the reviewed API deployment's SSH shell:

```sh
test "$SPRING_PROFILES_ACTIVE" = production || exit 1
test "$DB_USER" = uti_app || exit 1
cd /tmp/uti-phase6c-import || exit 1
sha256sum mlb-2023.json mlb-2024.json mlb-2025.json mlb-2026.json
# Match every hash before running these commands.
for year in 2023 2024 2025 2026; do
  java -jar /app/app.jar import-mlb-stats "mlb-$year.json" --dry-run || exit 1
done
# Review all rollback messages and expected counts before starting apply.
for year in 2023 2024 2025 2026; do
  java -jar /app/app.jar import-mlb-stats "mlb-$year.json" --apply || exit 1
done
java -jar /app/app.jar import-mlb-stats mlb-2026.json --apply
```

If using the loopback parity API in step 7, start it only for the comparison window. This flag is scoped to the process. Leave the service flag disabled and stop the temporary process after the test.

```sh
PUBLIC_CATEGORY_LEADERS_ENABLED=true java -jar /app/app.jar \
  --server.address=127.0.0.1 --server.port=18080 --spring.flyway.enabled=false
```

Use a separate terminal for the authenticated tunnel and save the four responses for the side-by-side audit.

```powershell
ssh -N -L 18080:127.0.0.1:18080 $apiSsh
# Run in a second terminal with the tunnel open.
foreach ($year in 2023..2026) {
  curl.exe -fsS "http://127.0.0.1:18080/api/v1/category-leaders?season=$year" -o "leaders-$year.json"
  if ($LASTEXITCODE -ne 0) { throw "Candidate read failed for $year" }
}
```

```powershell
railway cron run --service fantrax-roster-sync --environment production
$api = 'https://api.utifantasybaseball.com'
$leaders = "$api/api/v1/category-leaders"
curl.exe -i "$api/actuator/health"
curl.exe -fsS "$api/api/v1/player-stats/batting?season=2026&mlbId=660271&size=1"
curl.exe -fsS "$api/api/v1/player-stats/pitching?season=2026&mlbId=660271&size=1"
foreach ($year in 2023..2026) { curl.exe -fsS "${leaders}?season=$year" }
curl.exe -I "${leaders}?season=2026"
curl.exe -i -H 'Origin: https://utifantasybaseball.com' "${leaders}?season=2026"
curl.exe -i -H 'Origin: https://example.org' "${leaders}?season=2026"
curl.exe -i -X OPTIONS -H 'Origin: https://utifantasybaseball.com' -H 'Access-Control-Request-Method: GET' $leaders
curl.exe -i "${leaders}?season=2022"
curl.exe -i -X POST "${leaders}?season=2026"
curl.exe -i "$api/api/v1/import-mlb-stats"
curl.exe -i "$api/actuator/health/database"
```

Expected enabled responses are GET/HEAD/preflight `200`, foreign Origin `403`, unsupported method `405`, invalid or missing season `400`, and restricted paths `404`. With the flag disabled the leader path returns `404`. HEAD has no response body but still invokes ranking.

### Rollback and public resource limits

- Before Pages publication, leave the frontend on the legacy feed. Turn off `PUBLIC_CATEGORY_LEADERS_ENABLED` and redeploy the API variables if access was enabled. After publication, revert the frontend flag on current `main` and verify Pages rebuilt, keeping subsequent content commits. For immediate containment, turn off the API flag first. Home uses both legacy groups together while the interface is unavailable. The Player Details release can be reverted independently.
- If statistics imports fail, stop the batch and retain the original observations and last successful V2 revisions. Correct and re-export the affected seasons before retrying. If roster synchronization fails, restore the no-op override while diagnosing the failure. Prefer the reviewed V4-compatible API and worker images. The exact V3 worker accepted V4 locally with a forward-version warning, so it is an emergency rollback candidate only under the rehearsed settings. Verify the previous API deployment's profile, variable values and Phase 6A routes if rolling it back.
- Keep Flyway V4 and all observation history. A production database restore is a separate data-recovery decision requiring approval and accounting for writes after the backup. Never delete migration history or manually change checksums to make an older binary start.
- The feature returns a small payload, but each GET or HEAD ranks a complete season and repeated calls consume database CPU. CORS does not block clients that omit Origin. The route already limits inputs to one season, and the browser requests only its active season. All genuine ties are returned, so an unusually large tied set increases payload size. There is no server-side cache or rate limit in Phase 6C. Watch traffic, latency and database utilization during activation and disable the route if load is abnormal.
