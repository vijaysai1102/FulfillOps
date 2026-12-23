# Implementation status

Last updated: 22 December 2026. Tickets are described in [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md).

| Phase | Tickets | State | How it was checked |
|---|---|---|---|
| 1 Foundation, identity, gateway | FO-01 to FO-05 | Done | Unit and integration tests |
| 2 Catalog and inventory | FO-06 to FO-09 | Done | Integration tests, including 200 parallel reservations |
| 3 Orders and saga | FO-10 to FO-13 | Done | Unit and integration tests |
| 4 Fulfillment | FO-14 to FO-16 | Done | Integration tests |
| 5 Dashboard | FO-17 to FO-19 | Done | 25 component tests, 3 browser journeys against the running services |
| 6 End-to-end tests | FO-20 to FO-22 | Done | 7 scenarios with real processes, including two crashes |
| 7 Operations | FO-23 to FO-26 | Partly verified, see below | See below |
| 8 Evidence and documentation | FO-27 to FO-29 | Done | Raw results in `load-tests/results` |

## What is not fully verified

| Item | Checked | Not checked |
|---|---|---|
| Full stack in Docker Compose | All seven images build. All ten containers became healthy | An order flow with everything in Docker. With the 2 GB limit of the development machine the VM swapped and requests timed out. The browser journeys passed with the dashboard image in Docker and the services on the host |
| Kubernetes | All 24 objects pass strict schema validation | Deployment to a cluster |
| GitHub Actions | `actionlint` reports no problems | An actual run. The repository has no remote |
| `scripts/run-services.sh` | Nothing | Written for macOS and Linux, never executed |
| Grafana | All panels of both dashboards query Prometheus successfully with the services on the host | Scraping the services inside Compose |

Known functional limitations are listed in the [README](README.md#known-limitations).
