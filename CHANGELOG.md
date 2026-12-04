# Changelog

## 1.0.0

- Added account registration, BCrypt password hashing, JWT authentication, and role-based access for users and administrators.
- Added catalog management, paginated product search, cart management, transactional checkout, and order history.
- Added optimistic locking for stock and orders, stock restoration on eligible cancellations, and order-item name and price snapshots.
- Versioned the PostgreSQL schema with Flyway V1–V3 and added Testcontainers coverage for security, integrity, concurrency, and API behavior.
- Added Docker Compose, a local health endpoint, and a GitHub Actions verification workflow.
- Documented setup, the API contract, and project limitations. The Maven artifact and OpenAPI metadata report version 1.0.0.
