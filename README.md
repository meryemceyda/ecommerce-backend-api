# E-Commerce Backend API

## Project Overview

E-Commerce Backend API is a student portfolio project that implements a Spring Boot REST API for a small online store. Customers can register, sign in, browse the catalog, manage a cart, check out, and review their order history. Administrators manage the catalog, users, and order status. PostgreSQL stores the catalog, accounts, carts, and orders.

## Features

- Account registration, BCrypt password hashing, JWT login, and user and administrator roles.
- Public category and product browsing with paginated product search, filtering, and sorting.
- Personal profile, password changes, cart management, checkout, and order history.
- Transactional stock updates, optimistic locking, and order-item name and price snapshots.
- Administrator endpoints for catalog and user management, order review, and status changes.
- OpenAPI documentation, Flyway migrations, a Compose development environment, and automated tests.

## Technology Stack

| Area | Technology |
| --- | --- |
| Application | Java 17, Spring Boot 3.5.16, Spring MVC |
| Security | Spring Security OAuth2 Resource Server, HS256 JWT, BCrypt |
| Persistence | PostgreSQL 17, Spring Data JPA, Hibernate, Flyway |
| Build and API documentation | Maven Wrapper, springdoc-openapi, Swagger UI |
| Testing and tooling | JUnit 5, MockMvc, Testcontainers, Docker, Docker Compose, GitHub Actions |

## Architecture

The application is a layered monolith. Controllers handle HTTP, request validation, and response DTOs. Services apply authorization and business rules and define transaction boundaries. Spring Data repositories load and persist JPA entities.

~~~mermaid
flowchart TD
    Client["HTTP client"] --> Security["Spring Security and JWT"]
    Security --> Controllers["REST controllers and DTOs"]
    Controllers --> Services["Application services and transactions"]
    Services --> Repositories["Spring Data JPA repositories"]
    Repositories --> Database[("PostgreSQL")]
    Flyway["Flyway migrations at startup"] --> Database
~~~

## Database Design

The seven domain entities map to the tables below. A user may have one cart. The cart can contain a product only once. A product can appear on multiple order lines.

~~~mermaid
erDiagram
    USERS ||--o{ ORDERS : places
    USERS ||--o| CARTS : owns
    CATEGORIES ||--o{ PRODUCTS : contains
    ORDERS ||--o{ ORDER_ITEMS : contains
    PRODUCTS ||--o{ ORDER_ITEMS : referenced_by
    CARTS ||--o{ CART_ITEMS : contains
    PRODUCTS ||--o{ CART_ITEMS : referenced_by

    USERS {
        bigint id PK
        varchar email UK
        varchar role
    }
    CATEGORIES {
        bigint id PK
        varchar name
    }
    PRODUCTS {
        bigint id PK
        bigint category_id FK
        numeric price
        integer stock
        bigint version
    }
    ORDERS {
        bigint id PK
        bigint user_id FK
        varchar status
        numeric total_price
        timestamp created_at
        bigint version
    }
    ORDER_ITEMS {
        bigint id PK
        bigint order_id FK
        bigint product_id FK
        varchar product_name
        numeric unit_price
        integer quantity
    }
    CARTS {
        bigint id PK
        bigint user_id FK, UK
    }
    CART_ITEMS {
        bigint id PK
        bigint cart_id FK
        bigint product_id FK
        integer quantity
    }
~~~

Flyway creates and evolves the schema. V1 creates the tables, constraints, and indexes. V2 adds order versioning. V3 adds the order-item product name snapshot. Hibernate validates the schema at startup. PostgreSQL enforces foreign keys, email uniqueness, unique cart ownership, unique cart–product pairs, and price, stock, and quantity constraints.

## Getting Started

Run the commands from the repository root with Docker and Compose v2 available. Create a local `.env` from [`.env.example`](.env.example) using one of the snippets below. Each generates a distinct database password and JWT signing key without printing them. Keep `.env` private.

**Windows PowerShell**

~~~powershell
if (Test-Path -LiteralPath .env) { throw '.env already exists. Keep your existing configuration.' }
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $dbBytes = New-Object byte[] 32
    $jwtBytes = New-Object byte[] 32
    $rng.GetBytes($dbBytes)
    $rng.GetBytes($jwtBytes)
    $example = Get-Content -LiteralPath .env.example -Raw
    $example = $example.Replace('DB_PASSWORD=', 'DB_PASSWORD=' + [Convert]::ToBase64String($dbBytes))
    $example = $example.Replace('JWT_SECRET=', 'JWT_SECRET=' + [Convert]::ToBase64String($jwtBytes))
    Set-Content -LiteralPath .env -Value $example -Encoding ascii
} finally {
    $rng.Dispose()
}
~~~

**Linux or macOS** — requires OpenSSL.

~~~sh
(
  set -euC
  umask 077
  db_password=$(openssl rand -base64 32)
  jwt_secret=$(openssl rand -base64 32)
  while IFS= read -r line || [ -n "$line" ]; do
    case "$line" in
      DB_PASSWORD=) printf 'DB_PASSWORD=%s\n' "$db_password" ;;
      JWT_SECRET=) printf 'JWT_SECRET=%s\n' "$jwt_secret" ;;
      *) printf '%s\n' "$line" ;;
    esac
  done < .env.example > .env
)
~~~

Start the stack and wait for both services to report healthy.

~~~sh
docker compose config --quiet
docker compose up --build -d --wait
~~~

| Resource | Default URL |
| --- | --- |
| API base | `http://localhost:8080` |
| Swagger UI | `http://localhost:8080/swagger-ui/index.html` |
| OpenAPI JSON | `http://localhost:8080/v3/api-docs` |
| Health | `http://localhost:8080/actuator/health` |

Compose binds the API to the local loopback interface. PostgreSQL is available to the API over the internal `db` service and has no published host port. The catalog starts empty. Stop the stack with `docker compose down`. The named PostgreSQL volume retains the data.

## Environment Variables

| Variable | Default and purpose |
| --- | --- |
| `DB_PASSWORD` | Required PostgreSQL password paired with `DB_USERNAME`. |
| `JWT_SECRET` | Required HS256 signing key. Use Base64 encoding of at least 32 cryptographically random bytes. |
| `DB_NAME` | Compose database name. Defaults to `ecommerce`. |
| `DB_USERNAME` | PostgreSQL user. Defaults to `ecommerce` in Compose and must be set for a standalone application. |
| `DB_URL` | Required for a standalone application. Compose constructs `jdbc:postgresql://db:5432/<DB_NAME>`. |
| `JWT_EXPIRATION` | Token lifetime in milliseconds. Defaults to `900000`, or 15 minutes. |
| `API_PORT` | Compose loopback port. Defaults to `8080`. |
| `APP_ADMIN_BOOTSTRAP_ENABLED` | Absent by default. Set to `true` only for an intentional bootstrap. |
| `APP_ADMIN_BOOTSTRAP_FIRST_NAME`, `APP_ADMIN_BOOTSTRAP_LAST_NAME`, `APP_ADMIN_BOOTSTRAP_EMAIL`, `APP_ADMIN_BOOTSTRAP_PASSWORD` | Required identity and password when bootstrapping an administrator. |

Compose rejects empty required secrets. The application rejects malformed or too-short JWT signing keys. PostgreSQL credentials belong in the runtime environment, and Flyway uses that same datasource.

## API Endpoints

| Method and path | Access | Purpose |
| --- | --- | --- |
| `POST /auth/register` | Public | Register a `USER` |
| `POST /auth/login` | Public | Obtain a bearer token |
| `GET /products`, `GET /products/{id}` | Public | Browse products |
| `GET /categories`, `GET /categories/{id}` | Public | Browse categories |
| `POST /products`, `PUT /products/{id}`, `DELETE /products/{id}` | ADMIN | Manage products |
| `POST /categories`, `PUT /categories/{id}`, `DELETE /categories/{id}` | ADMIN | Manage categories |
| `GET /users/me`, `PUT /users/me`, `PUT /users/me/password` | USER, ADMIN | View or update the current account |
| `GET /users`, `POST /users` | ADMIN | List users or create a `USER` account |
| `GET /users/{id}`, `PUT /users/{id}`, `DELETE /users/{id}` | ADMIN | Manage an account |
| `GET /users/{id}/orders` | ADMIN | Page through orders for a given user |
| `GET /cart`, `POST /cart/items`, `PUT /cart/items/{productId}` | USER, ADMIN | View, add to, or update the current user's cart |
| `DELETE /cart/items/{productId}`, `DELETE /cart/items` | USER, ADMIN | Remove one line or clear the current cart |
| `POST /cart/checkout` | USER, ADMIN | Create an order from the current cart |
| `POST /orders`, `GET /orders/me` | USER, ADMIN | Create a direct order or list personal orders |
| `GET /orders/{id}` | Owner or ADMIN | Read an order |
| `GET /orders`, `PUT /orders/{id}/status` | ADMIN | List all orders or change order status |
| `GET /actuator/health`, `GET /v3/api-docs`, `GET /v3/api-docs.yaml`, `GET /swagger-ui/index.html` | Public | Health status and API documentation |

### Pagination and filtering

`GET /products`, `GET /users`, `GET /orders`, `GET /orders/me`, and `GET /users/{id}/orders` accept a zero-based `page` and `size`. The defaults are `0` and `20`. The maximum page size is `100`. They return `items`, `page`, `size`, `totalItems`, and `totalPages`. Users are ordered by ascending ID. Orders are ordered by descending ID.

Products also accept:

| Parameter | Behavior |
| --- | --- |
| `keyword` | Case-insensitive product-name substring. `%` and `_` are literal characters. |
| `categoryId` | Positive category ID. |
| `minPrice`, `maxPrice` | Inclusive nonnegative price bounds. The minimum cannot exceed the maximum. |
| `sort` | `id`, `name`, `price`, or `stock`, with optional `asc` or `desc`. The default is `id,asc`. Other fields use ascending ID to break ties. |

Filters apply together in the database. Invalid pagination, sorting, or filter parameters return HTTP 400.

### Error responses

`ApiError` provides `timestamp`, `status`, `error`, `message`, and `path`. `fieldErrors` is included for field-level validation errors.

~~~json
{
  "timestamp": "2026-01-01T12:00:00",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/products",
  "fieldErrors": {
    "size": "Size must be between 1 and 100"
  }
}
~~~

The API uses `401` for missing or invalid authentication, `403` for insufficient privileges, `404` for missing or hidden resources, and `409` for stock, state, uniqueness, or concurrency conflicts.

## Authentication and Authorization

Send `Authorization: Bearer <accessToken>` to protected endpoints. The API uses stateless sessions, validates the token signature, issuer, expiry, subject, and role, and verifies that the account still exists with that role. Personal cart, profile, and order-list endpoints derive the user ID from the token. A `USER` sees only their own order details, while an `ADMIN` can review other users' orders.

Registration always creates a `USER` account. Passwords must contain at least eight characters and fit within 72 UTF-8 bytes. `PUT /users/me/password` accepts `currentPassword` and `newPassword`. Profile updates leave the password unchanged.

### Bootstrap an administrator

Bootstrap is disabled by default. Start the normal Compose stack, then set the four bootstrap identity and password variables listed above in your shell. Run this one-off container in the foreground.

~~~sh
docker compose run --rm --no-deps -e APP_ADMIN_BOOTSTRAP_ENABLED=true -e APP_ADMIN_BOOTSTRAP_FIRST_NAME -e APP_ADMIN_BOOTSTRAP_LAST_NAME -e APP_ADMIN_BOOTSTRAP_EMAIL -e APP_ADMIN_BOOTSTRAP_PASSWORD api
~~~

From a second terminal or HTTP client, sign in through the normal API and confirm the account can access `GET /users?size=1`. Stop the one-off container and clear the bootstrap variables from the shell. A repeat bootstrap leaves an existing `ADMIN` unchanged and refuses to promote an existing `USER`. The administrator password is stored as a BCrypt hash.

## Example API Workflow

Use an HTTP client that supports `{{variable}}` substitution or replace each placeholder before sending. Set `baseUrl` to `http://localhost:8080`, choose a fresh `customerEmail` and a strong `customerPassword`, and store credentials and tokens in your client’s private environment.

### Seed an empty catalog

Sign in as the bootstrapped administrator to obtain `adminToken`. Create a category first, then use its returned `id` as `categoryId`.

~~~http
POST {{baseUrl}}/categories
Authorization: Bearer {{adminToken}}
Content-Type: application/json

{"name":"Accessories"}
~~~

~~~http
POST {{baseUrl}}/products
Authorization: Bearer {{adminToken}}
Content-Type: application/json

{"name":"USB-C Cable","description":"One-meter cable","price":19.90,"stock":10,"categoryId":{{categoryId}}}
~~~

### Register and sign in

~~~http
POST {{baseUrl}}/auth/register
Content-Type: application/json

{"firstName":"Demo","lastName":"Customer","email":"{{customerEmail}}","password":"{{customerPassword}}"}
~~~

~~~http
POST {{baseUrl}}/auth/login
Content-Type: application/json

{"email":"{{customerEmail}}","password":"{{customerPassword}}"}
~~~

Registration returns `201`. Login returns `200` with `accessToken` and `tokenType`. Save `accessToken` for the next requests.

### Browse, add to cart, and check out

~~~http
GET {{baseUrl}}/products?page=0&size=10&sort=price,asc&keyword=cable&categoryId={{categoryId}}&minPrice=5.00&maxPrice=30.00
~~~

Take the product ID from `items` and use it as `productId`.

~~~http
POST {{baseUrl}}/cart/items
Authorization: Bearer {{accessToken}}
Content-Type: application/json

{"productId":{{productId}},"quantity":2}
~~~

~~~http
POST {{baseUrl}}/cart/checkout
Authorization: Bearer {{accessToken}}
~~~

Adding an existing product increases its cart quantity. Checkout returns `201` with the new order. Verify an empty cart with `GET /cart` and find the order in `GET /orders/me`.

## Testing

Use Java 17 with a running Docker daemon. Testcontainers starts disposable PostgreSQL instances, applies Flyway V1–V3, and uses test-only authentication settings. A Compose stack is unnecessary for running the tests.

~~~powershell
.\mvnw.cmd -v
.\mvnw.cmd -B -ntp clean verify
~~~

~~~sh
./mvnw -B -ntp clean verify
~~~

The v1.0.0 verification completed **95 tests with zero failures, errors, or skips**. Coverage includes API authorization, JSON input limits, catalog pagination, migrations, checkout rollback, concurrent checkout, stock updates, and order status transitions. Maven reports are written to `target/surefire-reports`.

## Continuous Integration

The [GitHub Actions workflow](.github/workflows/ci.yml) runs for pushes to `main` and `develop`, pull requests, and manual dispatch. It uses Ubuntu, Java 17, the Maven dependency cache, and `./mvnw clean verify` after checking Docker access. It uploads the test text reports when present. See [GitHub Actions](https://github.com/meryemceyda/ecommerce-backend-api/actions/workflows/ci.yml) for current results.

## Technical Decisions

- **Transactional checkout.** Cart writes and checkout lock the owning user row. Checkout reads the cart, calls the same order service as direct ordering, persists the order, updates stock, and clears the cart within one transaction. A failure rolls back all changes. Competing checkout requests cannot both consume the same cart contents.
- **Stock and status consistency.** Products and orders use optimistic locking. Cancellation restores stock once and is allowed from `CREATED` or `CONFIRMED`. A shipped order can advance to `DELIVERED`.
- **Order snapshots and money.** New order lines store the product name and unit price at purchase. The application uses `BigDecimal`. PostgreSQL checks enforce up to 17 integer and two fractional digits without silently rounding an over-precision input.
- **Database reads and migrations.** Product filters and pagination execute in PostgreSQL. Order lists page through IDs before fetching order lines. Flyway owns schema changes, and Hibernate validates mappings with Open Session in View disabled.
- **Runtime packages.** The Temurin Java 17 runtime build refreshes packages from Alpine's main repository before switching to the unprivileged application user. The PostgreSQL build refreshes Debian packages and keeps the official PostgreSQL entrypoint. Use `docker compose build --pull --no-cache` to refresh both base images and rerun the package updates.

## Known Limitations

- Checkout records an order and adjusts stock. Payment and shipping integrations are outside the project scope.
- Email matching and uniqueness are case-sensitive.
- Changing a password does not immediately revoke a previously issued JWT. It can remain usable until its expiry.
- V3 backfills legacy order lines with the catalog name present during migration. Earlier product names cannot be recovered from the stored data.
- Flyway does not automatically baseline an existing unmanaged database. Existing data needs a separately verified migration plan.
- Adding items to a cart does not reserve stock. Availability and pricing are checked again at checkout.
- The Compose API binds to localhost. Login and registration rely on deployment-level rate limits if exposed externally. Registration conflicts can reveal whether an email is already registered.
- The local Compose configuration uses the PostgreSQL bootstrap role for application connections. A shared deployment needs separate migration and runtime roles.
- Placing an unpaid order reduces available stock until an eligible cancellation restores it. An externally exposed catalog needs controls on order volume and unpaid orders.
