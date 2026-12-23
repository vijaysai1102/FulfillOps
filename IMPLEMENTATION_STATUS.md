# Implementation status

Last updated: 23 December 2026. Tickets are described in [docs/IMPLEMENTATION_PLAN.md](docs/IMPLEMENTATION_PLAN.md).

| Phase | Tickets | State | How it was checked |
|---|---|---|---|
| 1 Foundation, identity, gateway | FO-01 to FO-05 | Done | Unit and integration tests |
| 2 Catalog and inventory | FO-06 to FO-09 | Done | Integration tests, including 200 parallel reservations |
| 3 Orders and saga | FO-10 to FO-13 | Done | Unit and integration tests |
| 4 Fulfillment | FO-14 to FO-16 | Done | Integration tests |
| 5 Dashboard | FO-17 to FO-19 | Done | 25 component tests, 3 browser journeys against the running services |
| 6 End-to-end tests | FO-20 to FO-22 | Done | 7 scenarios with real processes, including two crashes |
| 7 Operations | FO-23 to FO-26 | Done | Live monitoring check, full Docker stack, and CI, see below |
| 8 Evidence and documentation | FO-27 to FO-29 | Done | Raw results in `load-tests/results` |

## Full stack in Docker

Checked with a Docker memory limit of 4 GB: all twelve containers start, including Prometheus and Grafana. The three
browser journeys pass, 20 further orders were confirmed, Prometheus reaches all six services and every dashboard query
succeeds. With a limit of 2 GB the same stack swapped and requests timed out.

## Checked in GitHub Actions

Every push runs 13 jobs. The first run on 23 December 2026 (UTC) passed completely.

| Item | What CI does |
|---|---|
| Tests | Runs the backend, end-to-end and dashboard suites |
| Docker | Builds all images, starts the stack, places orders and runs the browser journeys |
| Kubernetes | Deploys to a temporary kind cluster, places orders through the ingress and runs the browser journeys |
| `scripts/run-services.sh` | Starts the services on Linux, places orders and stops them |

## What is not verified

| Item | Not checked |
|---|---|
| Kubernetes | A cloud cluster, and more than one replica per service |
| `scripts/run-services.sh` | macOS. It has only run on Linux |

Known functional limitations are listed in the [README](README.md#known-limitations).
