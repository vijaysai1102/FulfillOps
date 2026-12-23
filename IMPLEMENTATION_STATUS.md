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

## Full stack in Docker

Checked with a Docker memory limit of 4 GB: all twelve containers start, including Prometheus and Grafana. The three
browser journeys pass, 20 further orders were confirmed, Prometheus reaches all six services and every dashboard query
succeeds. With a limit of 2 GB the same stack swapped and requests timed out.

## What is not fully verified

| Item | Checked | Not checked |
|---|---|---|
| Kubernetes | All 24 objects pass strict schema validation | Deployment to a cluster |
| GitHub Actions | `actionlint` reports no problems | An actual run. The repository has no remote |
| `scripts/run-services.sh` | Syntax only | Written for macOS and Linux, never executed |

Known functional limitations are listed in the [README](README.md#known-limitations).
