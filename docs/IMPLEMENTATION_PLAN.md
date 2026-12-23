# FulfillOps implementation plan

The work is split into tickets grouped by phase. Each phase ends in one commit.
Progress is tracked in [IMPLEMENTATION_STATUS.md](../IMPLEMENTATION_STATUS.md).
A ticket is closed only when its check has actually been run.

## Decisions the specification left open

| Topic | Decision | Reason |
|---|---|---|
| Versions | Java 17 bytecode, Spring Boot 3.5.x, Spring Cloud 2025.0.x | Newest release train that is still Boot 3 |
| Shared code | `platform-common` holds technical code only (envelope, outbox, consumer, security, errors) | Avoids six copies without coupling domains |
| Tokens | RS256; identity signs, everyone else verifies through JWKS | No other service can mint a token |
| Authorization | Role to permission mapping lives in identity; services check permissions | Services do not hard-code roles |
| Inventory concurrency | `SELECT ... FOR UPDATE` in a fixed row order, plus database CHECK constraints | Hot SKUs would cause optimistic retry storms; ordering prevents deadlock |
| Warehouse allocation | One warehouse must cover the whole order | Avoids partially shipped orders; documented as a limitation |
| Outbox ordering | One active publisher per database through an advisory lock | `SKIP LOCKED` alone would break per-order ordering |
| Consumer idempotency | `processed_events` insert in the same transaction as the business change | Effectively-once processing, not exactly-once delivery |
| Out-of-order cancel/release | Tombstones: a cancel or release seen first blocks the later create or reserve | Topics are ordered individually, not relative to each other |
| Shipment cancellation | Extra `CANCELLED` shipment state | A cancelled shipment is not a failed one |
| End-to-end tests | Packaged jars run as real processes | Allows genuine kill/restart failure tests |

## Order state machine

`PENDING -> RESERVING_INVENTORY -> CONFIRMED -> PROCESSING -> SHIPPED -> DELIVERED`

- `RESERVING_INVENTORY -> FAILED`: rejected, expired or timed out
- `RESERVING_INVENTORY | CONFIRMED | PROCESSING -> CANCELLATION_PENDING -> CANCELLED`
- `CONFIRMED | PROCESSING -> FAILED`: fulfillment failed; stock is released
- `CANCELLATION_PENDING -> SHIPPED`: cancellation lost the race with the carrier

## Tickets

### Phase 1: foundation and identity
| ID | Ticket | Acceptance check |
|---|---|---|
| FO-01 | Maven multi-module build, wrapper, `.gitignore`, `.env.example` | `mvnw package` succeeds |
| FO-02 | `platform-common`: errors, correlation IDs, JWT resource server, permissions | Unit tests |
| FO-03 | `platform-common`: envelope, outbox, idempotent consumer, retry and DLT | Integration tests on PostgreSQL and Kafka |
| FO-04 | Identity: register, login, refresh rotation with reuse detection, profile, user admin | Integration tests |
| FO-05 | Gateway: routes, JWT, correlation, rate limit, timeouts, circuit breaker, error body, health view | Tests plus live routing |

### Phase 2: catalog and inventory
| ID | Ticket | Acceptance check |
|---|---|---|
| FO-06 | Catalog: products, categories, search, paging, indexes | Integration tests |
| FO-07 | Catalog: Redis cache-aside, invalidation, Redis-down fallback | Invalidation test |
| FO-08 | Inventory: warehouses, stock, adjustments, movements, low-stock alerts | Integration tests |
| FO-09 | Inventory: reserve, release, expire, consume; concurrency | Concurrent test never oversells |

### Phase 3: orders and saga
| ID | Ticket | Acceptance check |
|---|---|---|
| FO-10 | Orders: create, totals, snapshots, idempotency, search, timeline | Integration tests |
| FO-11 | Order state machine | Every transition pair tested |
| FO-12 | Saga orchestrator: persistence, deadlines, resend, compensation | Success, rejection, timeout, late-event tests |
| FO-13 | Resilient catalog client | Circuit and retry test |

### Phase 4: fulfillment
| ID | Ticket | Acceptance check |
|---|---|---|
| FO-14 | Tasks, shipments, pick/pack/ship/deliver, simulated carrier | Integration tests |
| FO-15 | Failure and cancellation race handling | Integration tests |
| FO-16 | Report endpoints in the owning services | Figures checked against rows |

### Phase 5: dashboard
| ID | Ticket | Acceptance check |
|---|---|---|
| FO-17 | App shell, sign-in, token refresh, role-aware navigation, shared components | Component tests |
| FO-18 | Overview, catalog, inventory pages | Browser run on the live API |
| FO-19 | Orders, fulfillment, administration pages | Browser run on the live API |

### Phase 6: tests
| ID | Ticket | Acceptance check |
|---|---|---|
| FO-20 | Cross-service end-to-end success and cancellation tests | Pass on real processes |
| FO-21 | Eight controlled failure scenarios | Each mapped to a passing test |
| FO-22 | Measured coverage | JaCoCo figures recorded |

### Phase 7: operations
| ID | Ticket | Acceptance check |
|---|---|---|
| FO-23 | Dockerfiles and Compose for the full stack | Images build; stack becomes healthy |
| FO-24 | Prometheus and Grafana dashboards | Targets up; panels return data |
| FO-25 | Kubernetes manifests | Schema validation |
| FO-26 | GitHub Actions | Workflow lint |

### Phase 8: evidence and documentation
| ID | Ticket | Acceptance check |
|---|---|---|
| FO-27 | k6 benchmarks and index comparison | Raw results stored with conditions |
| FO-28 | README, diagrams, event contracts, tracing guide, screenshots | Reviewed against the code |
| FO-29 | `RESUME_EVIDENCE.md` | Every number traceable to a run |

## Failure scenarios and their tests (FO-21)

| Scenario | Expected outcome |
|---|---|
| Inventory unavailable | Order waits, then confirms after restart |
| Consumer restarted | No lost or doubled reservation |
| Duplicate reservation command | Stock reserved once |
| Insufficient stock | Order `FAILED`, no stock held |
| Fulfillment failed | Stock released, order `FAILED` |
| Cancelled during processing | Shipment cancelled, stock released |
| Repeated create request | Same order returned |
| Delayed event | Late success after failure triggers release |

## Environment constraint

The development machine has 15 GB RAM and Docker is limited to 2 GB and 2 CPUs.
Benchmarks therefore run the services on the host and only the backing stores in
Docker. Results describe this machine, not production capacity.
