# Resume evidence

Every number here was measured in this repository on 22 December 2026. Sources are named so that each claim can be
checked before it is used.

## Facts

| Item | Value | Source |
|---|---|---|
| Microservices | 6: gateway, identity, catalog, inventory, order, fulfillment | `pom.xml` |
| REST endpoints | 47, including the JWKS and health endpoints | `@*Mapping` annotations in `*/src/main` |
| Event types and topics | 17 event types, 8 topics plus dead-letter topics | `EventTypes.java`, `Topics.java` |
| Databases | 5 PostgreSQL databases, one per stateful service | `infrastructure/docker/postgres` |
| Automated tests | 152: 117 backend, 7 end-to-end, 25 dashboard, 3 browser | README, section Test |
| Backend coverage | 92.1% lines, 76.9% branches | `scripts/coverage-summary.mjs` |
| CI pipeline | 13 jobs: all test suites, the full Docker stack, and a deployment to a temporary Kubernetes cluster | [Actions](https://github.com/vijaysai1102/FulfillOps/actions) |
| Dashboard coverage | 66.4% lines, 57.2% branches | `npm run test:coverage` |

## Benchmarks

Measured on one laptop. See [docs/performance-results.md](docs/performance-results.md) for conditions and all runs.

| Measurement | Result |
|---|---|
| Product search over 50,037 rows with a trigram index | 53.1 ms to 6.6 ms on average, 8 times faster |
| Product details with the Redis cache, median of 3 runs | 298 to 554 requests/s (1.9 times), p95 136 ms to 61 ms (55% lower) |
| 200 concurrent orders for 50 units | Exactly 50 confirmed, stock 0, nothing oversold |
| Inventory-service killed while 20 orders were placed | All 20 confirmed after the restart, each reserved exactly once |

## Technology

Java 17, Spring Boot 3.5, Spring Cloud Gateway, Spring Security, Spring Data JPA, Resilience4j, PostgreSQL, Flyway, Kafka,
Redis, React, TypeScript, Tailwind CSS, Docker, Kubernetes, GitHub Actions, JUnit 5, Testcontainers,
Playwright, k6, Prometheus, Grafana.

## Resume bullets

- Built an order and inventory platform with 6 Spring Boot microservices, Kafka and PostgreSQL. Used an orchestrated saga,
  transactional outbox and idempotent consumers to keep orders and stock consistent through service crashes.
- Prevented overselling with ordered row locks and idempotent reservations. In a test with 200 concurrent orders for 50
  units, exactly 50 were confirmed.
- Made product search 8 times faster (53 ms to 7 ms over 50,000 products) with a PostgreSQL trigram index, and raised
  product lookup throughput 1.9 times with a Redis cache.
- Wrote 152 automated tests with Testcontainers, Playwright and process-level crash scenarios, reaching 92% backend line
  coverage. Load testing with k6 exposed a circuit breaker fault that I fixed and covered with a regression test.

## Do not claim

- **Production use or production scale.** All results come from one laptop with synthetic data.
- **Exactly-once delivery.** Delivery is at least once, and processing is idempotent.
- **Kubernetes in production.** CI deploys to a temporary single-node cluster with one replica per service. No cloud
  cluster was used, and running several replicas was not tested.
- **A high order rate.** On this laptop, about 20 orders per second was the limit, and confirmation took 1 to 9 seconds
  on average at that rate.

The code was written with the help of an AI assistant. Be ready to explain each design decision;
[docs/architecture.md](docs/architecture.md) lists them with their trade-offs.
