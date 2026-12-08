# Phase 2A local database initialization

Use PowerShell in the standalone backend checkout. The commands target the existing local PostgreSQL 17 installation. Keep the password in the current shell and enter it only at the masked prompt if needed.

## Select Java 21 and validate the roster

```powershell
Set-Location 'C:\Users\steve\OneDrive\Documents\GitHub\uti-fantasy-baseball-backend'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
java -version
.\mvnw.cmd -v
if ($LASTEXITCODE -ne 0) { throw 'Maven Wrapper failed.' }
.\mvnw.cmd -DskipTests package
if ($LASTEXITCODE -ne 0) { throw 'Backend package failed.' }

$jar = 'target\fantasybaseball-0.0.1-SNAPSHOT.jar'
$rosters = '..\uti-fantasy-recap\data\rosters.js'
$manifest = 'imports\uti-2027-roster-manifest.json'
java -jar $jar import-rosters $rosters $manifest --dry-run
if ($LASTEXITCODE -ne 0) { throw 'Roster validation failed.' }
```

The inspected export returned `VALID` for season 2027, observed on 2026-11-13. It contained 10 teams and 397 entries, with no unresolved assets. The export omitted 10 Fantrax team IDs and 397 Fantrax asset IDs.

## Inspect the database before applying V1

```powershell
if ([string]::IsNullOrWhiteSpace($env:DB_PASSWORD)) {
    $localPassword = Read-Host 'PostgreSQL password for uti_app' -AsSecureString
    $env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', $localPassword).Password
    Remove-Variable localPassword
}
if ([string]::IsNullOrWhiteSpace($env:DB_PASSWORD)) { throw 'DB_PASSWORD is required.' }
$env:DB_URL = 'jdbc:postgresql://localhost:5432/uti_fantasy_baseball'
$env:DB_USER = 'uti_app'
$env:SPRING_DATASOURCE_URL = $env:DB_URL
$env:SPRING_DATASOURCE_USERNAME = $env:DB_USER
$env:SPRING_DATASOURCE_PASSWORD = $env:DB_PASSWORD
$psql = 'C:\Program Files\PostgreSQL\17\bin\psql.exe'
$pgArgs = @('-X', '-w', '-h', 'localhost', '-p', '5432', '-U', 'uti_app',
            '-d', 'uti_fantasy_baseball', '-v', 'ON_ERROR_STOP=1')
$previousPgPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $env:DB_PASSWORD
    & $psql @pgArgs -c 'SELECT current_database(), current_user, current_schema(), version();' `
        -c "SELECT n.nspname AS schema_name, c.relname AS object_name, c.relkind AS kind FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname !~ '^pg_' AND n.nspname <> 'information_schema' ORDER BY 1, 2;" `
        -c "SELECT n.nspname AS schema_name, p.proname AS routine FROM pg_catalog.pg_proc p JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace WHERE n.nspname = current_schema() ORDER BY 2;" `
        -c "SELECT has_schema_privilege(current_schema(), 'CREATE') AS can_create, to_regclass('flyway_schema_history') AS flyway_history;"
    if ($LASTEXITCODE -ne 0) { throw 'Database authentication or schema inspection failed.' }
} finally {
    $env:PGPASSWORD = $previousPgPassword
    Remove-Variable previousPgPassword
}
```

Proceed if the target schema is empty and `can_create` is true, or if the schema already contains this backend's successfully migrated V1 and Flyway can validate it. If `flyway_history` exists, inspect it in pgAdmin before proceeding.

```sql
SELECT installed_rank, version, description, script, installed_on, success
FROM flyway_schema_history
ORDER BY installed_rank;
```

If the schema contains unexpected objects or migration history, pause for review. Flyway clean is disabled and automatic baselining is off.

## Apply the roster and start the backend

Use the same PowerShell session after reviewing the preflight. The first `--apply` starts Spring without an HTTP server, validates or applies Flyway V1 as needed, then runs the roster import transaction. The second invocation should report `UNCHANGED` with the same snapshot ID.

```powershell
java -jar $jar import-rosters $rosters $manifest --apply
if ($LASTEXITCODE -ne 0) { throw 'Roster import failed.' }
java -jar $jar import-rosters $rosters $manifest --apply
if ($LASTEXITCODE -ne 0) { throw 'Repeat import failed.' }
java -jar $jar
```

Run these requests from another PowerShell terminal while Spring Boot is running.

```powershell
$base = 'http://localhost:8080'
Invoke-RestMethod "$base/api/health"
Invoke-RestMethod "$base/actuator/health"
Invoke-RestMethod "$base/actuator/health/database"
Invoke-RestMethod "$base/api/v1/leagues"
Invoke-RestMethod "$base/api/v1/seasons?league=uti&season=2027"
$teams = Invoke-RestMethod "$base/api/v1/teams?league=uti&season=2027"
$players = Invoke-RestMethod "$base/api/v1/players?query=Ohtani"
$players | ConvertTo-Json -Depth 6
foreach ($team in $teams) {
    $result = Invoke-RestMethod "$base/api/v1/teams/$($team.id)/roster?season=2027&asOf=2026-11-13"
    [pscustomobject]@{ Team = $result.teamName; Entries = $result.entries.Count; Snapshot = $result.snapshotId }
}
```

For a future import, repeat the dry run and apply commands with the new roster and an independently verified manifest containing the correct season, teams and roster counts. The API can read the new snapshot after the import transaction commits. Stop the backend with Ctrl+C and close the shell when finished with the database credentials.

## Read-only pgAdmin verification

Connect to `uti_fantasy_baseball` as `uti_app` and use the same target schema as the application. The statements below assume the migration and roster import succeeded. If the database started empty, expect one league, one season, ten franchises and season teams, 396 players, 397 assets, one snapshot and 397 entries. If the database already held approved imports, use the scoped snapshot query and compare the repeat run's snapshot ID.

```sql
SELECT current_database(), current_user, current_schema();

SELECT 'leagues' AS entity, count(*) AS total FROM league
UNION ALL SELECT 'seasons', count(*) FROM season
UNION ALL SELECT 'franchises', count(*) FROM team
UNION ALL SELECT 'season teams', count(*) FROM season_team
UNION ALL SELECT 'players', count(*) FROM player
UNION ALL SELECT 'player assets', count(*) FROM player_asset
UNION ALL SELECT 'roster snapshots', count(*) FROM roster_snapshot
UNION ALL SELECT 'roster entries', count(*) FROM roster_entry;

SELECT rs.id AS snapshot_id, s.year, s.source_league_id,
       rs.observed_on, rs.imported_at,
       COUNT(DISTINCT rst.season_team_id) AS team_count,
       COUNT(re.id) AS entry_count
FROM roster_snapshot rs
JOIN season s ON s.id = rs.season_id
JOIN league l ON l.id = s.league_id
JOIN roster_snapshot_team rst ON rst.snapshot_id = rs.id
LEFT JOIN roster_entry re ON re.snapshot_id = rst.snapshot_id
                         AND re.season_team_id = rst.season_team_id
WHERE l.slug = 'uti' AND s.year = 2027 AND rs.observed_on = DATE '2026-11-13'
GROUP BY rs.id, s.year, s.source_league_id
ORDER BY rs.imported_at DESC, rs.id DESC;

SELECT p.id AS player_id, p.mlb_id, pa.id AS asset_id, pa.role,
       re.source_name, re.slot, rst.source_team_name, rs.id AS snapshot_id
FROM player p
JOIN player_asset pa ON pa.player_id = p.id
JOIN roster_entry re ON re.asset_id = pa.id
JOIN roster_snapshot rs ON rs.id = re.snapshot_id
JOIN roster_snapshot_team rst ON rst.snapshot_id = re.snapshot_id
                             AND rst.season_team_id = re.season_team_id
JOIN season s ON s.id = rs.season_id
JOIN league l ON l.id = s.league_id
WHERE p.mlb_id = 660271 AND l.slug = 'uti' AND s.year = 2027
  AND rs.observed_on = DATE '2026-11-13'
ORDER BY rs.imported_at DESC, rs.id DESC, pa.role;
```

For each matching snapshot, Ohtani should have one player UUID shared by two distinct asset UUIDs with roles `HITTER` and `PITCHER`.
