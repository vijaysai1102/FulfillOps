# Operations

## Monitoring

Start Prometheus and Grafana next to the stack:

```shell
docker compose --profile monitoring up -d
```

- Grafana: http://localhost:3001, user `admin`, password `GRAFANA_ADMIN_PASSWORD` from `.env`
- Prometheus: http://localhost:9090

If the services run on the host through `scripts/run-services`, first set `PROMETHEUS_CONFIG=prometheus-host.yml` in `.env`.

| Dashboard | Shows |
|---|---|
| FulfillOps: services | Availability, request rate, p95 response time, HTTP errors, heap, CPU, database connections |
| FulfillOps: orders and events | Order transitions, confirmation time, reservation results, shipments, event rate and delay, consumer lag, outbox backlog, saga timeouts, dead letters, cache hits |

Alert rules are in `infrastructure/monitoring/prometheus/alerts.yml`. No Alertmanager is configured, so alerts are only
visible in Prometheus.

## Trace one order

Each request has a correlation ID. The gateway accepts `X-Correlation-Id` or creates one, and it travels in HTTP
headers, in every event and in every log line.

1. Open the order in the dashboard and copy the correlation ID. It is also in `GET /api/v1/orders/{id}`.
2. Search the logs of all services:

   ```shell
   docker compose logs --no-log-prefix | grep <correlation-id>
   ```

   On Windows with services on the host:

   ```powershell
   Select-String -Path target/run/*.log -Pattern '<correlation-id>'
   ```

3. `GET /api/v1/orders/{id}/timeline` shows each event, the current saga step, the number of attempts and the last error.

## Common problems

| Sign | Meaning | Action |
|---|---|---|
| Order stays in `RESERVING_INVENTORY` | Inventory or Kafka does not answer | Check `fulfillops_outbox_pending` and the health page. The order continues on its own after recovery, or fails after five attempts |
| `fulfillops_outbox_pending` grows | The service cannot reach Kafka | Restore Kafka. Nothing is lost |
| `fulfillops_events_dead_lettered_total` rises | An event cannot be processed | Read the record in the `.dlt` topic. Its headers contain the exception. Fix the cause, then send the record to the original topic again |
| Order stays in `CANCELLATION_PENDING` | Fulfillment or inventory is down | Restore the service. Compensation is repeated until it succeeds |
| `503 SERVICE_UNAVAILABLE` from the gateway | A circuit is open or 200 calls to one service are already running | Check the health of the service named in the gateway log |
