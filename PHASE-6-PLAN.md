# Phase 6A · MLB statistics in Team Player Details

## Verified implementation

- Team Player Details loads batting and pitching for a selected player with a positive MLB ID. Each request uses `size=1` and the selected MLB season. The selector covers 2023–2026 and defaults to 2026 independently of the 2027 fantasy roster. A new request cancels the previous one and the card checks that the response belongs to the current selection before rendering it.
- Batting shows home runs, RBI and hits. Pitching shows innings, strikeouts and earned runs. The card displays an em dash for a null stat, preserves zero and distinguishes an empty group from a failed request. The Show ratings, roster fallback and role-specific fantasy assets continue to use their existing data. MLB statistics are unavailable for 2022.
- The API selects the latest season observation, ordered by `observed_at`, and returns its source and timestamps. The queries use SELECTs. Production accepts GET and HEAD on the exact `/api/v1/player-stats/batting` and `/api/v1/player-stats/pitching` paths when `PUBLIC_PLAYER_STATS_ENABLED=true`. Both paths return 404 by default. Public requests require a positive MLB ID and a season from 2000 through the current UTC year. Page size is capped at 100.
- The existing CORS policy permits the configured HTTPS site, GET and HEAD, and the Accept request header, with credentials disabled. OPTIONS serves CORS preflight only. Import commands remain CLI-only, and production exposes aggregate Actuator health. Flyway migrations, the schema and Fantrax synchronization are outside this change.

The PostgreSQL 18.7 review used a separate `uti_phase6_dev` restore of the verified post-V3 backup. The full backend suite and frontend suite passed, including 12 backend and 85 frontend tests. The packaged API passed 155 local HTTP checks with the production profile, covering the unset, false and true flag states. The Angular production build contains `https://api.utifantasybaseball.com/api/v1`. A mobile-width Chrome check verified selection, the 2024 pitching empty state and a simulated statistics outage with roster and The Show ratings still available. The Ohtani checks use MLB ID `660271`.

| MLB season | Home runs | Pitching outs |
| --- | ---: | ---: |
| 2023 | 44 | 396 |
| 2024 | 54 | No pitching record |
| 2025 | 55 | 141 |
| 2026 | 30 | 257 |

## Production rollout after approval

1. Record the reviewed backend SHA, the previous successful V3-compatible Railway API deployment and its variable settings, the reviewed frontend SHA, and the current published Pages SHA and successful workflow run. Verify that the API uses the production profile and private PostgreSQL, that Flyway is already at V3 and that the post-V3 restore remains available. Keep the existing Fantrax worker release and schedule in service.
2. Keep the frontend change off `main`. Manually deploy the reviewed backend revision to the Railway **API service** with `PUBLIC_PLAYER_STATS_ENABLED=false` or unset. Leave Railway automatic deployments disabled. Wait for aggregate health and verify startup logs show Flyway validation at V3. Confirm the leagues, seasons, teams and a representative 2027 roster still respond, and both stats paths return 404.
3. Set `PUBLIC_PLAYER_STATS_ENABLED=true` on the **API service** and deploy that variable change on the same reviewed revision. Wait for aggregate health again. Check GET and HEAD on both stats paths. Check missing or invalid filters and `size=101` for 400, POST for 405, and restricted Actuator and import paths for 404. Verify CORS from the Pages origin and rejection of a different origin. Compare Ohtani's four seasons with the table, verify the provenance and confirm 2022 returns empty.
4. Only after the API passes, publish the reviewed frontend change to `main`. The checked-in `deploy-pages.yml` runs on pushes to `main`, manual dispatch on `main`, and successful configured scheduled workflows for `main`. The job checks out current `main`. Verify the Pages workflow succeeds and the deployed SHA includes the reviewed change. On the published Team page, select both Ohtani roster entries, switch 2026 to 2024, and confirm the stats, rating and team controls. Check that the legacy pages load and confirm the next normal Fantrax sync receipt in the worker logs.

Example checks for the approved release window:

```powershell
$api = 'https://api.utifantasybaseball.com'
$batting = "$api/api/v1/player-stats/batting"
$pitching = "$api/api/v1/player-stats/pitching"
curl.exe -i "$api/actuator/health"
curl.exe -i -H "Origin: https://utifantasybaseball.com" "${batting}?season=2026&mlbId=660271&size=1"
curl.exe -I "${pitching}?season=2026&mlbId=660271&size=1"
curl.exe -i "${batting}?season=2026"
curl.exe -i "${pitching}?season=2026&mlbId=660271&size=101"
curl.exe -i -X POST "${batting}?season=2026&mlbId=660271"
curl.exe -i "$api/actuator/health/database"
```

## Rollback

- **Before Pages publication.** Keep the frontend change off `main`. Set `PUBLIC_PLAYER_STATS_ENABLED=false` and redeploy the API variables. Verify both routes return 404 and the roster and aggregate health still work. If the API release itself regresses, use Railway's **Rollback** action on the recorded V3-compatible API deployment. Check the restored profile, private database settings, flag and public endpoints.
- **After Pages publication.** For a frontend regression, revert the Phase 6A frontend changes on current `main` and leave subsequent scheduled data commits in place. Wait for the automatic Pages build to publish that revert and verify Team details, roster selection and fallback. For an ordinary full rollback, then disable the API flag and verify both routes return 404. If the API needs immediate containment, disable the flag first. Open pages may temporarily show a stats error while ratings and rosters continue to work.
- Rollback affects the API and Pages releases. Keep the V3 database and Fantrax worker operating. Use the existing [Railway deployment runbook](RAILWAY-DEPLOYMENT.md) for the API rollback controls.

## Remaining release risks

- Pages can publish current `main` after a successful scheduled refresh as well as a direct push. Keep the Phase 6A frontend change off that branch until backend activation is verified.
- The two enabled routes are public. CORS controls browser access, and callers without an Origin header can query the API. The MLB ID filter and page-size limit bound individual responses. Phase 6A adds no rate limiting.
- Data checks reflect the verified restore. Live Railway configuration, the public edge, and the published Pages build are release-window checks. The selector covers the four reviewed MLB seasons. Future seasons require verified data and a frontend selector update.
