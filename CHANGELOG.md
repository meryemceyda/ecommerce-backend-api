# Changelog

## 1.0.0

- Added account registration, BCrypt password hashing, JWT authentication, and role-based access for users and administrators.
- Added catalog management, paginated product search, cart management, transactional checkout, and order history.
- Added optimistic locking for stock and orders, stock restoration on eligible cancellations, and order-item name and price snapshots.
- Versioned the PostgreSQL schema with Flyway V1–V3 and added Testcontainers coverage for security, integrity, concurrency, and API behavior.
- Added Docker Compose, a local health endpoint, and a GitHub Actions verification workflow.
- Documented setup, the API contract, and project limitations. The Maven artifact and OpenAPI metadata report version 1.0.0.
- Applied security updates to Jackson, embedded Tomcat, PostgreSQL JDBC, Commons Lang, Log4j, and the test-scoped Commons Compress dependency. Added JSON parsing limits.
- Updated the Compose database to PostgreSQL 17.12 and added Alpine and Debian package updates during image builds. The Java 17 regression suite completed 95 tests with zero failures, errors, or skips.
