# Railway production deployment

GitHub Pages serves Angular at `https://utifantasybaseball.com`. Railway will serve Spring Boot at `https://api.utifantasybaseball.com`, with PostgreSQL reachable over Railway's private network. The Angular production build still uses static data. Switch its data source only after the backend rollout is verified and separately approved.

## 1. Create the production services

1. In Railway, create a project and use its production environment. Add a PostgreSQL service named `Postgres`. Choose PostgreSQL 17 and place the service and API in the same region. Verify that its data directory is on the attached persistent volume. Leave Public Access and the TCP proxy off.
2. Add an API service named `uti-api` from the standalone backend GitHub repository. Set root directory to the repository root, use the Dockerfile builder, and use the default Docker entrypoint. The build runs `./mvnw -B -ntp clean verify` on Java 21. The runtime uses Java 21, Spring Boot 4.2, and an unprivileged container user. The database-backed integration test runs separately with the disposable database variables in [AGENTS.md](AGENTS.md). No persistent volume is needed on the API.
3. Add the API variables below before deploying. The table assumes that the database service is named exactly `Postgres`. Railway resolves references in the Variables tab.

| API variable | Value |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `production` (also the container default) |
| `DB_URL` | `jdbc:postgresql://${{Postgres.RAILWAY_PRIVATE_DOMAIN}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}?sslmode=require` |
| `DB_USER` | `uti_app`, the dedicated schema owner created below |
| `DB_PASSWORD` | The password set for `uti_app`. Store it in Railway Variables. |
| `PUBLIC_FRONTEND_ORIGIN` | `https://utifantasybaseball.com` (also the profile default) |
| `PORT` | Leave unset so Railway supplies it. If explicitly setting a target port, set this to the same value. |

Use `jdbc:postgresql://` with separate username and password variables. Railway's `DATABASE_URL` uses a different scheme. This setup requires the SSL-enabled Railway PostgreSQL template. Keep all credentials in Railway Variables and keep the production profile and Railway credentials out of the local development shell. The default profile still uses port 8080 and the local PostgreSQL setup in [LOCAL-DATABASE.md](LOCAL-DATABASE.md). [Railway PostgreSQL](https://docs.railway.com/databases/postgresql) · [Private networking](https://docs.railway.com/networking/private-networking)

4. Use the PostgreSQL service's **Copy SSH Command** from the Railway dashboard. In that container, open `psql` on the production database using the template administrator. The variable references in this command are expanded inside the DB container.

   ```sh
   PGPASSWORD="$PGPASSWORD" psql -h 127.0.0.1 -p "$PGPORT" -U "$PGUSER" -d "$PGDATABASE" -v ON_ERROR_STOP=1
   ```

   In `psql`, confirm the database is the newly provisioned production database. Create the app role and enter its password interactively at the prompts.

   ```sql
   SELECT current_database(), current_user;
   CREATE ROLE uti_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION;
   \password uti_app
   SELECT format('GRANT CONNECT ON DATABASE %I TO uti_app', current_database()) \gexec
   GRANT USAGE, CREATE ON SCHEMA public TO uti_app;
   \q
   ```

   Store the same password in the API's `DB_PASSWORD`. The app role owns the objects it creates for Flyway and the existing roster CLI. Its DDL and write access are for migrations and authenticated operator imports. The public edge allows roster reads only.

5. In the API service settings under Deploy, set **Healthcheck Path** to `/actuator/health` and **Healthcheck Timeout** to 300 seconds. Deploy the API. Flyway applies migrations at runtime over the private connection. Hibernate validates the schema. Railway waits up to 300 seconds for `GET /actuator/health`, which reports only aggregate status and includes database connectivity. Check the deployment logs for successful migration and startup. Railway uses this health check when promoting a deployment. [Railway health checks](https://docs.railway.com/deployments/healthchecks)

## 2. Import the reviewed roster over Railway SSH

Do this before publishing the API domain. Use the approved 2027 snapshot from the frontend checkout, `../uti-fantasy-recap/data/rosters.js`, and `imports/uti-2027-roster-manifest.json` from this repository. The approved snapshot is dated 2026-11-13. Its SHA-256 is `38c050acaa31f0e86998e70e9b7a2a21a042d06189b6d15d18cb98300007f5e6`. Check the source file hash with `Get-FileHash ../uti-fantasy-recap/data/rosters.js -Algorithm SHA256` in PowerShell. Review the contents and take a database backup before applying. Keep the files outside the container image and use the SSH session for both file transfer and execution. [Railway SSH and SFTP](https://docs.railway.com/cli/ssh)

1. Register an SSH key with Railway and use the dashboard's production API service SSH command. For the `scp` commands, use **Copy Service Instance ID** as the SSH username while the service has no public domain. Run the import against a single deployment instance and avoid redeploying while transferring or importing.
2. Inside the API container, make a private directory. If it already exists, inspect it before reusing it.

   ```sh
   mkdir -m 700 /tmp/uti-roster-import
   ```

3. From the local backend checkout, replace `SERVICE_INSTANCE_ID` in these commands.

   ```powershell
   scp ../uti-fantasy-recap/data/rosters.js SERVICE_INSTANCE_ID@ssh.railway.com:/tmp/uti-roster-import/rosters.js
   scp imports/uti-2027-roster-manifest.json SERVICE_INSTANCE_ID@ssh.railway.com:/tmp/uti-roster-import/manifest.json
   ```

4. In the API container, confirm the active profile and the uploaded hash, then run the packaged CLI. The dry run validates files without writing to PostgreSQL. Require `VALID`, 10 teams, 397 entries and zero unresolved identities before applying.

   ```sh
   test "$SPRING_PROFILES_ACTIVE" = production || exit 1
   cd /tmp/uti-roster-import
   sha256sum rosters.js
   java -jar /app/app.jar import-rosters rosters.js manifest.json --dry-run
   ```

   After reviewing the dry run, apply once. A repeat of the same input should return `UNCHANGED`. Delete the uploaded staging files after checking the summary.

   ```sh
   java -jar /app/app.jar import-rosters rosters.js manifest.json --apply
   rm -- rosters.js manifest.json
   cd /tmp
   rmdir /tmp/uti-roster-import
   ```

## 3. Verify and publish the API

Verify the service through the Railway SSH tunnel if the domain is still private. For example, `ssh -N -L 18080:127.0.0.1:PORT SERVICE_INSTANCE_ID@ssh.railway.com`, substituting the actual API container port. In a separate terminal, use the base URL `http://127.0.0.1:18080` for the checks below. After verification, in the API service's Public Networking settings add the custom domain `api.utifantasybaseball.com`. Add exactly the CNAME and verification TXT records Railway supplies, wait for TLS, and repeat the checks using `https://api.utifantasybaseball.com`. Leave existing frontend DNS records in place. [Railway custom domains](https://docs.railway.com/networking/domains/working-with-domains)

```powershell
$api = 'https://api.utifantasybaseball.com'
curl.exe -i "$api/actuator/health"
curl.exe -i -H "Origin: https://utifantasybaseball.com" "$api/api/v1/leagues"
curl.exe -i -H "Origin: https://example.com" "$api/api/v1/leagues"
curl.exe -i "$api/actuator/env"
curl.exe -i "$api/actuator/health/database"
curl.exe -i "$api/api/v1/import-rosters"
$teams = Invoke-RestMethod "$api/api/v1/teams?league=uti&season=2027"
$teams.Count
$rosters = foreach ($team in $teams) { Invoke-RestMethod "$api/api/v1/teams/$($team.id)/roster?season=2027" }
($rosters.entries | Measure-Object).Count
```

Expect health `200` with `{"status":"UP"}`, an exact frontend CORS header on the first league request, `403` for the other origin, `404` on the three blocked routes, and totals of 10 teams and 397 entries. Verify both Ohtani assets are present and use separate asset IDs.

### Public data contract

The production filter allows `GET` and `HEAD` for `/api/v1/leagues`, `/api/v1/seasons`, `/api/v1/teams`, `/api/v1/teams/{uuid}/roster`, and `/actuator/health`. Browser preflights for the API are limited to the single configured HTTPS origin and read methods, without cookies or authorization headers. Player directory search, detailed health, other Actuator endpoints, and all write/import routes are outside the public allowlist. Error responses omit exception messages and stack traces.

CORS restricts browser access. Anyone can read the allowlisted data directly. Those responses contain league/team names, roster observations, slots, player names, MLB IDs, internal UUIDs, source dates, and upstream identifiers where present. Review and approve the snapshot and its identifiers as public before uploading. The current pilot uses the published 2027 observation. Keep private drafts, member contact details, credentials and unreviewed data out of this database's publicly readable snapshots. The import command remains an operator-only CLI via authenticated Railway SSH.

## 4. Backups and rollback

- Enable daily and weekly volume backups after reviewing Railway's plan and storage charges. Take a manual backup before imports and schema changes. Keep a separately protected logical PostgreSQL backup for recovery outside the Railway environment, made through authenticated private access. Test a restore before relying on it.
- For an application regression, use the previous successful deployment's **Rollback** action in Railway. Confirm that its schema expectations are compatible with the current database. Railway rolls back the Docker image and custom variables, so verify restored credentials and profile settings before accepting traffic. Spring Boot's Flyway startup validates migrations and does not reverse them. Keep future schema migrations compatible with the prior release while a rollback may be needed. [Railway deployment actions](https://docs.railway.com/deployments/deployment-actions)
- For database corruption or an incorrect import, pause writer access, take a fresh backup of the affected volume, and select the last known-good recovery point. Review the staged volume replacement in Railway before applying. Confirm Flyway history, aggregate health, and roster counts after restoring. Keep the previous volume until validation succeeds. A volume restore can discard writes made after the backup. [Railway volume backups](https://docs.railway.com/volumes/backups)

Cloud deployment, restore rehearsal, and custom-domain validation are operator steps. The checked-in Dockerfile is the Linux/Java 21 verification path. To exercise the same build on a Linux host with Docker, run `docker build --progress=plain -t uti-api:verify .` from the backend checkout.

Keep Spring AI optional. If added later, inject a provider key only into the authorized backend service via Railway Variables, scope and rotate it, and leave the AI capability disabled when its own profile or key is absent. Keep provider keys out of build arguments, browser bundles, and logs.

