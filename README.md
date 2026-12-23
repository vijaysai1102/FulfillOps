# FulfillOps

[![CI](https://github.com/vijaysai1102/FulfillOps/actions/workflows/ci.yml/badge.svg)](https://github.com/vijaysai1102/FulfillOps/actions/workflows/ci.yml)

[Architecture](docs/architecture.md) · [Event contracts](docs/event-contracts.md) · [Operations](docs/operations.md) · [Deployment](docs/deployment.md) · [Performance](docs/performance-results.md) · [Status](IMPLEMENTATION_STATUS.md)

FulfillOps manages orders, stock and shipments across several warehouses. Six Spring Boot services work together through
Kafka events. A saga keeps orders and stock consistent when a service crashes, a message arrives twice or a customer
cancels at a bad moment. A React dashboard shows the live state.

![Overview page](docs/images/overview.png)

| Order timeline | Fulfillment task |
|---|---|
| ![Order details with timeline](docs/images/order-detail.png) | ![Shipment dialog](docs/images/shipment.png) |

All data is synthetic. Payment and carrier are simulated.

## Services

| Service | Port | Responsibility |
|---|---:|---|
| `api-gateway` | 8080 | Routing, token check, rate limits, timeouts, circuit breakers, correlation IDs |
| `identity-service` | 8081 | Accounts, sign-in, rotating refresh tokens, roles and permissions |
| `catalog-service` | 8082 | Products, categories, search, Redis cache |
| `inventory-service` | 8083 | Warehouses, stock, reservations, movement history, low-stock alerts |
| `order-service` | 8084 | Orders, order states, saga, timeline, order reports |
| `fulfillment-service` | 8085 | Warehouse tasks, shipments, simulated carrier |
| `frontend` | 3000 | Dashboard, served by nginx |

`platform-common` is a library with technical code that all services share: outbox, event consumer, security and errors.

```mermaid
flowchart LR
  Web[React dashboard] --> Gateway[API gateway]
  Gateway --> Identity & Catalog & Inventory & Order & Fulfillment
  Order <--> Kafka[(Kafka)]
  Inventory <--> Kafka
  Fulfillment <--> Kafka
  Catalog & Gateway --> Redis[(Redis)]
  Identity & Catalog & Inventory & Order & Fulfillment --> PG[(PostgreSQL<br/>one database each)]
```

Sequence, compensation, state and database diagrams are in [docs/architecture.md](docs/architecture.md).

## Technology

Java 17, Spring Boot 3.5, Spring Cloud Gateway, Spring Data JPA, Spring Security, Resilience4j, Flyway, PostgreSQL 16,
Kafka 3.9, Redis 7, React 19, TypeScript, Tailwind CSS 4, TanStack Query, Recharts, Docker Compose, Kubernetes,
GitHub Actions, JUnit 5, Testcontainers, Playwright, k6, Prometheus and Grafana.

## Run it with Docker

You need Docker with **at least 4 GB of memory**. Docker Desktop with WSL 2 takes the limit from
`%UserProfile%\.wslconfig`. With 2 GB the services start, but swap so heavily that requests time out.

**Windows (PowerShell)**

```powershell
Copy-Item .env.example .env    # then change the passwords in .env
docker compose up --build --detach --wait
node --env-file=.env scripts/seed-demo.mjs    # optional: 40 demo orders, needs Node.js 22
```

**macOS and Linux**

```shell
cp .env.example .env    # then change the passwords in .env
docker compose up --build --detach --wait
node --env-file=.env scripts/seed-demo.mjs
```

Open http://localhost:3000 (if another program uses that port, set `FRONTEND_PORT` in `.env`) and sign in with a demo account. The password is `DEMO_USER_PASSWORD` from `.env`.

| Account | Role |
|---|---|
| `admin@fulfillops.example` | Operations admin |
| `inventory@fulfillops.example` | Inventory manager |
| `operator@fulfillops.example` | Fulfillment operator |
| `purchasing@northwind.example`, `supplies@contoso.example` | Customers |

The API documentation is at http://localhost:8080/swagger-ui.html. `docker compose down` stops the stack, and
`docker compose down --volumes` also deletes the data.

## Develop

This needs less Docker memory, because only PostgreSQL, Kafka and Redis run in containers. You need JDK 17 or later and
Node.js 22.

| Step | Windows (PowerShell 7) | macOS and Linux |
|---|---|---|
| Start backing services | `docker compose up -d --wait postgres redis kafka` | same |
| Build | `.\mvnw.cmd -DskipTests install` | `./mvnw -DskipTests install` |
| Start the services | `./scripts/run-services.ps1 start` | `./scripts/run-services.sh start` |
| Start the dashboard | `cd frontend; npm ci; npm run dev` | `cd frontend && npm ci && npm run dev` |
| Stop the services | `./scripts/run-services.ps1 stop` | `./scripts/run-services.sh stop` |

The dashboard then runs at http://localhost:5173. Set `JAVA_HOME` before you start the services.

## Test

```shell
./mvnw verify                      # unit, integration and end-to-end tests; needs Docker
node scripts/coverage-summary.mjs  # coverage table from the last run
cd frontend && npm run test:coverage && npm run lint && npm run build
```

Browser tests need a running stack:

```shell
cd frontend
npx playwright install chromium
APP_URL=http://localhost:3000 DEMO_USER_PASSWORD=<value from .env> npm run test:e2e
```

Latest result of each suite on 22 December 2026, all passed:

| Suite | Tests |
|---|---:|
| Backend unit and integration tests, with real PostgreSQL, Kafka and Redis in Testcontainers | 117 |
| End-to-end scenarios with all services as separate processes | 7 |
| Dashboard component and unit tests | 25 |
| Browser journeys against running services | 3 |

Measured coverage: backend **92.1% of lines and 76.9% of branches**, dashboard **66.4% of lines and 57.2% of branches**.
The end-to-end and browser tests are not included in these figures.

The end-to-end tests start six JVMs. On a heavily loaded computer they can fail because requests exceed the gateway
timeout of 5 seconds. This happened that day with the processor at 100%: one request timed out, which also made three
later scenarios fail, and one dashboard test failed too. Both suites passed when repeated. The crash scenarios now
always restart the service they stopped, so one failure no longer spreads.

### Failure scenarios

| Scenario | Result | Test |
|---|---|---|
| Inventory-service crashes while orders arrive | All orders are confirmed after the restart, each reserved once | `OrderLifecycleIT.reservesEveryOrderExactlyOnceWhenInventoryCrashes` |
| Fulfillment-service is down | The shipment is created once after the restart | `OrderLifecycleIT.createsMissedShipmentsWhenFulfillmentRestarts` |
| The same create request arrives eight times at once | One order | `OrderLifecycleIT.createsOneOrderForRepeatedRequests` |
| Not enough stock | Order fails, nothing stays reserved | `OrderLifecycleIT.failsAnOrderThatExceedsStockWithoutReservingAnything` |
| Fulfillment fails | Order fails, stock is released | `OrderLifecycleIT.releasesStockWhenFulfillmentFails` |
| Customer cancels during picking | Shipment is cancelled, then stock is released | `OrderLifecycleIT.releasesStockWhenAnOrderIsCancelledDuringPicking` |
| Reservation command arrives twice | Stock is reserved once | `InventoryIT.reservesOnceForDuplicateAndResentCommands` |
| Reservation succeeds after the order gave up | The late reservation is released | `OrderIT.timeoutResendsThenFailsAndLateSuccessIsCompensated` |

## API

Every path starts with `/api/v1` and goes through the gateway. Lists are paged with `page`, `size` and `sort`.

| Area | Endpoints |
|---|---|
| Sign-in | `POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout` |
| Users | `GET, PUT /users/me`, `PUT /users/me/password`, `GET /users`, `PUT /users/{id}/roles`, `PATCH /users/{id}/status`, `GET /roles` |
| Catalog | `GET, POST /products`, `GET, PUT /products/{id}`, `GET /products/batch`, `GET, POST /categories`, `PUT, DELETE /categories/{id}` |
| Inventory | `GET /inventory`, `GET /inventory/{sku}`, `POST /inventory/adjustments`, `PATCH /inventory/stock-levels/{id}`, `GET, POST /inventory/reservations`, `POST /inventory/reservations/{id}/release`, `GET /inventory/movements`, `GET, POST /warehouses`, `PUT /warehouses/{id}` |
| Orders | `GET, POST /orders`, `GET /orders/{id}`, `GET /orders/{id}/timeline`, `POST /orders/{id}/cancel`, `GET /orders/activity` |
| Shipments | `GET /shipments`, `GET /shipments/{id}`, `PATCH /shipments/{id}/status`, `POST /shipments/{id}/assign`, `GET /shipments/activity` |
| Reports and health | `GET /reports/order-summary`, `/reports/inventory-summary`, `/reports/fulfillment-summary`, `GET /system/health` |

`POST /orders` requires an `Idempotency-Key` header. Repeating a request with the same key returns the first order.

## Performance

Measured on one laptop. Conditions, all runs and problems found are in [docs/performance-results.md](docs/performance-results.md).

| Measurement | Result |
|---|---|
| Search index, 50,037 products | Average query time 53.1 ms without, 6.6 ms with the index |
| Redis cache for product details, median of three runs | 298 requests/s without, 554 requests/s with the cache; p95 136 ms and 61 ms |
| 200 orders at once for 50 units | 50 confirmed, 150 failed, 0 oversold |
| 20 orders per second for 30 seconds, three runs | Every order confirmed; average time to confirm between 1.1 s and 9.2 s |

## Known limitations

- One warehouse must have the whole order in stock. Orders are not split.
- After an administrator disables a user, the current access token still works for up to 15 minutes.
- Without `JWT_PRIVATE_KEY`, identity-service creates a temporary key. A restart then ends all sessions.
- A shipped or delivered order cannot be returned.
- If a reservation expires at the same moment as its order is confirmed and shipped, the stock needs a manual correction.
- `OrderCreated` and `LowStockDetected` are published, but no service consumes them yet.
- Compose and the local Kubernetes overlay run one Kafka broker and the `kafka-native` image, which is meant for development.
- CI deploys the Kubernetes manifests to a temporary single-node cluster with one replica per service. They have not run
  on a cloud cluster or with several replicas.
- Prometheus evaluates the alert rules, but no Alertmanager sends them anywhere.
