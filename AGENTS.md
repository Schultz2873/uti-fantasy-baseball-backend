# UTI Fantasy Baseball backend

This is the standalone Spring Boot API. The sibling checkout `../uti-fantasy-recap` is a separate Angular, TypeScript and Tailwind project deployed to GitHub Pages at utifantasybaseball.com. See [the implementation roadmap](BACKEND-ROADMAP.md) for the frontend inventory, proposed contracts and approval gates.

## Current work

- The roadmap is a proposal awaiting approval. Begin implementation only after the user approves the relevant phase.
- The standalone app uses Java 21, Maven, Spring Boot 4.2.0, Spring Data JPA, Lombok and PostgreSQL 17. The base package is `com.uti.fantasybaseball`. The local API listens on port 8080 and exposes `GET /api/health`.
- Local PostgreSQL uses database `uti_fantasy_baseball` and login `uti_app` on port 5432. Supply `DB_PASSWORD` through the environment. Keep secrets out of source, artifacts, logs and browser config.
- The frontend checkout also contains a local `backend/` draft scaffold. Treat it as existing work and consult the roadmap before integrating anything from it.

## Implementation conventions

- Organize Java by feature. Use controllers for HTTP and validation, DTOs for API contracts, services for business rules and transactions, and repositories for persistence. Keep JPA entities internal.
- After approval, let Flyway own schema changes and use Hibernate validation. Add a new migration for changes to a schema already in use.
- Preserve source IDs and source season context. An MLB person can have separate hitter and pitcher assets and different fantasy owners. A name is a display field and can be a matching hint. Require evidence before linking ambiguous identities.
- Keep historical teams, names, results and roster observations. Treat an import timestamp as evidence of what was observed at that time.
- Keep GitHub Pages, existing URLs, layouts, import outputs and workflows working throughout cutover. Adapt data services before changing page components or calculation logic.
- Keep early endpoints read-only. Future draft, lineup or commissioner writes require authentication and league-scoped authorization in the service layer.

## Verification

- Use `.\mvnw.cmd test` in this checkout with the required test database configuration. Use disposable PostgreSQL for schema and import integration tests.
- In the frontend checkout use `node --test`, `npm.cmd run typecheck:scripts` and, for frontend changes, `npm.cmd run build` on Windows. Check both repositories independently before committing.
