# Phase 4 Fantrax roster synchronization

## V5 authentication recovery - production pending

Use backend `46e89bc78fc0ed818299383a1f23394ee384d1c2` on `recovery/fantrax-v5` and `FANTRAX_EXPORTER_REF=12781d1f07dc17fa4f77d6be8b8bef405ad3f237`. The Linux amd64 build used Dockerfile.sync. All three exporter blobs matched Git and the JAR contained V1 through V5 only. On a disposable V5 restore, the default entrypoint rolled back dry run and applied one snapshot with 10 teams, 397 entries and zero unresolved assets.

1. After approval, verify the recovery branch points exactly to the V5 commit and publish that branch if needed. Keep automatic deploys off. Work outside the daily window with no active run. Record the current snapshot, deployment and private backup.
2. Change only fantrax-roster-sync. Stage the variables below in dry-run mode before switching the source branch. Rebuild from the recovery branch with the new pin. Verify the deployment source SHA and build pin. Never use master for this recovery.
3. Keep the cron schedule configured for manual triggers. Count any execution triggered by settings changes. Run once per mode as described below. Verify exit 0, no missing IDs, no unresolved assets and unchanged snapshot and audit counts on dry run. Reconcile any changes against December 15 before authorizing apply.
4. After apply verify one new observation and receipt, ownership, MLB IDs and role-specific assets. Verify the next scheduled run before reconsidering Phase 6E.5. On failure suspend scheduling, wait for exit and inspect the last committed receipt before any retry. Keep the API and schema unchanged.

The Angular Team lineup continues reading the production roster API and retaining its static fallback. The frontend repository's scheduled GitHub workflow still publishes legacy JavaScript rosters, ratings and standings separately. PostgreSQL is updated by a short-lived Railway cron worker in the API's production environment.

## Architecture and cost

A Railway cron service runs the existing frontend Fantrax exporter and backend Java importer, closes its database connections and exits. It uses the existing PostgreSQL service over private networking. This adds no always-on worker, public database proxy, HTTP import endpoint or cloud-to-cloud artifact token. Actual charges depend on runtime and plan.

An authenticated GitHub Actions workflow could trigger the Railway job with a scoped Railway token. GitHub-hosted runners cannot directly reach the Railway private network. Running the export in Actions would also require a reviewed artifact handoff and authentication for private artifacts. A persistent self-hosted runner, private-network relay or always-on worker adds operational overhead for one daily export. Use Railway cron and its manual trigger for this league. [Railway Cron](https://docs.railway.com/cron-jobs) · [Railway private networking](https://docs.railway.com/networking/private-networking)

## Setup

1. Deploy the updated API backend and verify Flyway V2, aggregate production health, and the existing lineup before adding a writer. Take a PostgreSQL backup. No V1 changes are required.
2. After reviewing and publishing the frontend exporter code, copy its full Git commit SHA. In the same Railway project and environment, add a separate service from the **backend** repository. Name it `fantrax-roster-sync`. Use the repository root and default Docker entrypoint. Leave public networking and HTTP health checks disabled. Use one replica and turn off automatic restart on failure. The shell wrapper bounds source fetching and importing so a stuck run does not indefinitely block the next schedule.
3. Set the worker's variables. Secrets belong in Railway Variables. The worker's Fantrax credential is an integration credential separate from future owner logins. Do not put it in a URL, build argument or source file.

| Worker variable | Value |
| --- | --- |
| `RAILWAY_DOCKERFILE_PATH` | `Dockerfile.sync` |
| `FANTRAX_EXPORTER_REF` | Reviewed 40-character frontend commit SHA |
| `SPRING_PROFILES_ACTIVE` | `production` |
| `DB_URL` | Same private JDBC URL with `sslmode=require` as the API |
| `DB_USER` | `uti_app` |
| `DB_PASSWORD` | The `uti_app` secret |
| `FANTRAX_API_KEY` | Required runtime secret for the authenticated exporter. Rebuild with a reviewed exporter pin that sends the key in the POST body. |
| `FANTRAX_SECRET_ID` | Optional additional integration credential for league requests. |
| `ROSTER_SYNC_MODE` | `--dry-run` initially |

4. Run the worker manually. In a linked Railway CLI project run `railway cron run --service fantrax-roster-sync --environment production` after configuring the service schedule. Start with `45 13 * * *` (13:45 UTC once daily). Confirm the first dry run passes and the current API observation remains current. A dry run imports within a transaction and rolls it back. It does not write an audit row.
5. Update `ROSTER_SYNC_MODE` to `--apply` and trigger a manual run. Check the worker log and the audit table. Compare team coverage, counts, player asset IDs and the observation date at the public roster API before relying on the daily job. [Railway Cron CLI](https://docs.railway.com/cli/cron)

## Identity and completeness

- Fantrax identifies the league through the explicit 2027 roster season mapping. The 2026 standings mapping remains independent. Renew a season by updating both the frontend roster configuration and the backend season manifest, then reviewing team mappings and the worker's selected manifest.
- Team IDs are the keys in `getTeamRosters.rosters`. The exporter checks each against `getLeagueInfo.teamInfo`. Fantrax asset IDs come from `rosterItems[].id` and are checked against the `getPlayerIds` catalog. The backend uses the season's reviewed Fantrax team ID to franchise and legacy slug crosswalk.
- For MLB identity, the exporter uses the official MLB catalog across current and prior seasons and a reviewed crosswalk for known ambiguities and spelling differences. Ambiguous names receive no guessed ID. Unmapped assets without an existing authoritative Fantrax association require review. Correct the crosswalk using source evidence, then update the pinned exporter commit. The database verifies existing IDs and roles before attaching new source IDs. Ohtani's hitter and pitcher remain separate assets.
- Version 1 of the Fantrax JSON format contains its format marker, league ID, season, UTC observation time, and team and player identifiers. The legacy JavaScript tuple format and original manifest remain supported. For versioned exports, the importer checks exact team coverage, requires at least 30 entries per team, validates rows and uniqueness, rejects stale or conflicting observations, and rejects a net decline of more than five entries on any team or twelve across the league relative to the last observation. Fantrax supplies no independently verified per-team entry count in these responses, so the coverage checks cannot detect every otherwise well-formed partial roster. If a real roster rules change exceeds the guardrails, inspect Fantrax and review the limits before importing.
- Timestamped snapshots record when the complete source response was collected in UTC. The database separately records import time. Replaying the exact observation returns `UNCHANGED`. A new collection is a new observation even if the roster is unchanged. Imports serialize through the existing transaction advisory lock. The importer records asset additions, drops, owner changes and slot/position/status changes without treating them as confirmed trades.

## Monitoring and recovery

Use Railway's authenticated worker logs and private Postgres SSH. From the Postgres container, open the same SSL `psql` session described in [RAILWAY-DEPLOYMENT.md](RAILWAY-DEPLOYMENT.md). The following queries show recent attempts, their duration, observation dates, and the last successful sync.

```sql
SELECT status, started_at, finished_at - started_at AS duration,
       source_observed_at, snapshot_id, team_count, entry_count, player_count,
       unresolved_count, message
FROM roster_sync_run
ORDER BY started_at DESC LIMIT 20;

SELECT finished_at, source_observed_at, snapshot_id
FROM roster_sync_run
WHERE status IN ('IMPORTED', 'UNCHANGED')
ORDER BY finished_at DESC LIMIT 1;

SELECT kind, count(*)
FROM roster_snapshot_change
WHERE snapshot_id = (
    SELECT snapshot_id FROM roster_sync_run
    WHERE status = 'IMPORTED' ORDER BY finished_at DESC LIMIT 1
)
GROUP BY kind ORDER BY kind;
```

Failed attempts leave the last roster snapshot in place. Export, parser and database failures have controlled audit messages. Reviewed identity issues appear in the authenticated worker log. A terminated process or unavailable database can leave an old `RUNNING` record or prevent an audit write. Compare that record with Railway's run status. Retry transient errors with a fresh manual run. For stale, incomplete or conflicting data, review the source before retrying. To pause, disable the cron schedule or return the worker to `--dry-run`. Keep the API and database running. A fresh retry has a new observation, while an exact replay is idempotent.


## Local verification in PowerShell

Run these from the frontend checkout. The versioned export goes outside the Git working tree.

```powershell
$phase4Export = Join-Path $env:TEMP 'uti-fantrax-rosters.json'
node scripts/fantrax/update-rosters.js --sync-export $phase4Export
npm.cmd test
npm.cmd run build
```

Open a separate PowerShell terminal in the backend checkout with Java 21 and a **disposable PostgreSQL database**. Set the database name and credentials for that test instance. These example settings match a disposable loopback instance with its own port. A dry run can apply Flyway migrations during startup, so use this against disposable PostgreSQL only.

```powershell
$phase4Export = Join-Path $env:TEMP 'uti-fantrax-rosters.json'
$env:PHASE1_TEST_DB_URL = 'jdbc:postgresql://127.0.0.1:55432/uti_phase4_test'
$env:PHASE1_TEST_DB_USER = 'uti_test'
$phase4Password = Read-Host 'Disposable PostgreSQL password' -AsSecureString
$env:PHASE1_TEST_DB_PASSWORD = [System.Net.NetworkCredential]::new('', $phase4Password).Password
.\mvnw.cmd -B -ntp clean verify
$env:DB_URL = $env:PHASE1_TEST_DB_URL
$env:DB_USER = $env:PHASE1_TEST_DB_USER
$env:DB_PASSWORD = $env:PHASE1_TEST_DB_PASSWORD
$phase4Jar = 'target/fantasybaseball-0.0.1-SNAPSHOT.jar'
java -jar $phase4Jar sync-rosters $phase4Export imports/uti-2027-sync-manifest.json --dry-run
java -jar $phase4Jar sync-rosters $phase4Export imports/uti-2027-sync-manifest.json --apply
java -jar $phase4Jar sync-rosters $phase4Export imports/uti-2027-sync-manifest.json --apply
Remove-Item Env:DB_PASSWORD, Env:PHASE1_TEST_DB_PASSWORD
```

Expect rollback during the dry run, then `IMPORTED` and `UNCHANGED` with the same snapshot ID for an unused disposable database. The integration suite also exercises concurrent replay, season isolation, and the existing roster API.

## Backups and spending

- Check the current workspace plan and PostgreSQL service's **Backups** tab. Where scheduled backups are available, enable daily backups and weekly retention. Take a manual backup before applying V2 or enabling imports. Where scheduling is unavailable, arrange a weekly encrypted custom-format PostgreSQL logical dump over authenticated Railway SSH. Store it in existing private backup storage, outside Git, keep at least four weekly copies, and rehearse restore against an isolated database. This option needs no public PostgreSQL listener. Keep an independent logical backup even when Railway snapshots are available. Railway volume backups are billed for incremental storage and restore into the original project and environment. [Railway backups](https://docs.railway.com/volumes/backups)
- In **Workspace Usage → Set Usage Limits**, configure a compute email alert relative to the existing monthly usage. Review worker duration, CPU, memory and deployment failures after the first week, and watch PostgreSQL volume and backup growth. Set a workspace hard limit only after accounting for the API and database because reaching it takes workloads offline. [Railway cost controls](https://docs.railway.com/pricing/cost-control)
- At 30 daily runs per month lasting one to three minutes, averaging 0.5–1 GB of RAM and 0.25–1 vCPU, the worker adds roughly **$0.01–$0.07/month in metered compute** at published container rates. The estimate excludes existing charges, backup growth, and network egress. Confirm the actual duration and usage before relying on it. [Railway pricing](https://docs.railway.com/pricing/plans)

To roll back activation, disable the schedule first and leave the last successful observation available through the API. A prior API image that lacks V2 may fail Flyway validation against a migrated database. Prefer a compatible API build with the worker stopped. Preserve V2 and its history. If a data restore is necessary, follow the backup and restore procedure in [RAILWAY-DEPLOYMENT.md](RAILWAY-DEPLOYMENT.md).
