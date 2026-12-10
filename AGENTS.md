# UTI Fantasy Baseball backend

This is the standalone Spring Boot API. The sibling checkout `../uti-fantasy-recap` is a separate Angular, TypeScript and Tailwind project deployed to GitHub Pages at utifantasybaseball.com. See [the implementation roadmap](ROADMAP.md) for the frontend inventory, proposed contracts and approval gates.

## Current work

- Phase 2A was approved and the 2027 roster was initialized locally. Phase 2B uses the read-only API for the local Angular Team lineup. The frontend roadmap documents startup and the static production source.
- The standalone app uses Java 21, Maven, Spring Boot 4.2.0, Spring Data JPA, Lombok and PostgreSQL 17. The base package is `com.uti.fantasybaseball`. The local API listens on port 8080 and exposes `GET /api/health`.
- Local PostgreSQL defaults to database `uti_fantasy_baseball` and login `uti_app` on port 5432. Supply `DB_PASSWORD` through the environment. Use `DB_URL` and `DB_USER` to select a disposable database. Keep secrets out of source, artifacts, logs and browser config.
- Start the API with `.\mvnw.cmd spring-boot:run` under Java 21. Use `GET /actuator/health/database` for the PostgreSQL check.
- Follow [LOCAL-DATABASE.md](LOCAL-DATABASE.md) before applying Flyway or importing into the existing local database. Inspect the schema first and stop if its objects or Flyway history are unexpected.
- Phase 3 prepares Railway deployment ahead of automated Fantrax synchronization. Follow [RAILWAY-DEPLOYMENT.md](RAILWAY-DEPLOYMENT.md) for production variables, private database access, the public read allowlist, imports and rollback. Keep Spring AI optional and store future provider keys only in authorized backend runtime variables.

## Implementation conventions

- Organize Java by feature. Use controllers for HTTP and validation, DTOs for API contracts, services for business rules and transactions, and repositories for persistence. Keep JPA entities internal.
- Flyway owns schema changes and Hibernate validates mappings. Add a new versioned migration for changes to a schema already in use.
- Preserve source IDs and source season context. An MLB person can have separate hitter and pitcher assets and different fantasy owners. A name is a display field and can be a matching hint. Require evidence before linking ambiguous identities.
- Keep historical teams, names, results and roster observations. Treat an import timestamp as evidence of what was observed at that time.
- Keep GitHub Pages, existing URLs, layouts, import outputs and workflows working throughout cutover. Adapt data services before changing page components or calculation logic.
- Keep early endpoints read-only. Future draft, lineup or commissioner writes require authentication and league-scoped authorization in the service layer.

## Verification

- Build with `.\mvnw.cmd verify`. Set `PHASE1_TEST_DB_URL`, `PHASE1_TEST_DB_USER` and, when needed, `PHASE1_TEST_DB_PASSWORD` for the integration test. Use disposable PostgreSQL because the test creates a fresh schema.
- Run the packaged JAR with `import-rosters <rosters.js> <manifest.json> --dry-run` before using `--apply`. The import requires a season crosswalk and independently verified per-team row counts. See the roadmap for the current UTI fixture and commands.
- In the frontend checkout use `node --test`, `npm.cmd run typecheck:scripts` and, for frontend changes, `npm.cmd run build` on Windows. Check both repositories independently before committing.

Phase 4 uses a separate private Railway cron worker. Follow [FANTRAX-SYNC.md](FANTRAX-SYNC.md) for pinned exporter releases, dry runs, private monitoring and recovery. Keep the legacy Pages exports and versioned database imports compatible.

Phase 5A keeps MLB statistics on the player record and Fantrax ownership on role-specific assets. See [PHASE-5-DATA-ARCHITECTURE.md](PHASE-5-DATA-ARCHITECTURE.md) for the local import, API and rollout. Preserve SQL nulls for unavailable statistics.


Phase 5B is rehearsal and rollout documentation only. Before future V3 activation, follow [PHASE-5-DEPLOYMENT.md](PHASE-5-DEPLOYMENT.md) to pause roster writes, coordinate both image revisions, import over private access, and preserve the production allowlist.
