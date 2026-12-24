# Architecture Decision Records

Short records of hard-to-reverse decisions: what was decided, why, and what it costs. Format follows Michael Nygard's ADR template. Files are named `NNNN-title-with-dashes.md`.

To add one, copy [template.md](template.md) to the next number. Don't rewrite an accepted ADR to change the decision; write a new one that supersedes it and update the old one's status.

| # | Decision | Status |
| --- | --- | --- |
| [0001](0001-java-and-spring-boot-backend.md) | Java and Spring Boot for the backend | Accepted |
| [0002](0002-agpl-3-license.md) | AGPL-3.0 license | Accepted |
| [0003](0003-flyway-for-schema-migrations.md) | Flyway for schema migrations | Accepted |
| [0004](0004-database-access-approach.md) | Database access with `JdbcClient` and plain SQL | Accepted |
| [0005](0005-formatting-and-linting.md) | Formatting and linting (Prettier, ESLint, Spotless) | Frontend linting superseded by 0011 |
| [0006](0006-feature-based-structure.md) | Feature-based structure on both sides | Accepted |
| [0007](0007-swappable-data-providers.md) | Swappable bank-data providers, plus file import | Accepted |
| [0008](0008-swappable-ai-providers.md) | Swappable AI providers; the app works without AI | Accepted |
| [0009](0009-postgresql-19-pinned.md) | PostgreSQL 19, pinned to one major version everywhere | Accepted |
| [0010](0010-passkey-first-sign-in.md) | Passkey-first sign-in, with a setup code for the first passkey | Missing-code behavior superseded by 0012; setup session superseded by 0013 |
| [0011](0011-frontend-linting-and-typescript-version.md) | Oxlint for frontend linting; TypeScript 7 with TypeScript 6 alongside for tools | Accepted |
| [0012](0012-generated-setup-code-in-logs.md) | Generate the setup code when `SETUP_CODE` isn't set, and print it in the log | Accepted |
| [0013](0013-setup-code-unlocks-registration-only.md) | The setup code unlocks passkey registration only | Accepted |
| [0014](0014-api-error-codes.md) | API error codes | Accepted |
| [0015](0015-database-roles.md) | Separate database roles for the app and for migrations | Accepted |
| [0016](0016-token-encryption.md) | Encrypt provider tokens with AES-256-GCM from the JDK | Accepted |
| [0017](0017-money-as-decimal-strings.md) | Money crosses the API as decimal strings | Accepted |
| [0018](0018-plaid-over-http.md) | Call Plaid over HTTP with `RestClient`, not the Plaid Java SDK | Accepted |
| [0019](0019-amount-sign-convention.md) | Positive amounts mean money in | Accepted |
| [0020](0020-sync-jobs.md) | Sync jobs in Postgres, queued by webhooks and an hourly catch-up | Accepted |
| [0021](0021-categorize-in-the-sync-transaction.md) | Categorize transactions inside the sync's transaction | Accepted |
| [0022](0022-charts-with-recharts.md) | Charts with Recharts, with a data table and keyboard scrubbing | Accepted |
| [0023](0023-store-each-days-qualifying-rank.md) | Store each day's qualifying rank and derive the held rank from it | Superseded by [0024](0024-store-each-days-rank-statuses.md) |
| [0024](0024-store-each-days-rank-statuses.md) | Store each day's rank statuses in one map | Accepted |
| [0025](0025-store-merchant-logos-on-the-server.md) | Store merchant logos on the server | Accepted |
| [0026](0026-generate-rank-steps-on-read.md) | Generate rank steps on every read; store only goals, payoff order, and loan routes | Accepted |
| [0027](0027-drag-and-drop-with-dnd-kit.md) | Drag and drop with dnd-kit | Accepted |
| [0028](0028-reports-read-totals-or-filtered-ranges.md) | Reports read monthly totals or a filtered range | Accepted |
| [0029](0029-report-setups-as-json.md) | Report setups are stored as one JSON document | Accepted |
| [0030](0030-households-own-the-data-with-row-level-security.md) | Households own the data, guarded by row-level security | Accepted |
| [0031](0031-profile-photos-in-postgres.md) | Profile photos live in Postgres | Accepted |
| [0032](0032-peer-data-offline-python-pipeline.md) | Peer data from an offline Python pipeline, shipped as a repeatable migration | Accepted |
