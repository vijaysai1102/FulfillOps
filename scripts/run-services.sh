#!/usr/bin/env bash
# macOS and Linux counterpart of run-services.ps1. Usage: ./scripts/run-services.sh start|stop
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
run_directory="$root/target/run"
services=(identity-service:8081 catalog-service:8082 inventory-service:8083 order-service:8084 fulfillment-service:8085 api-gateway:8080)
startup_timeout_seconds=120

start_services() {
  [[ -f "$root/.env" ]] || { echo "Copy .env.example to .env first." >&2; exit 1; }
  set -a; source "$root/.env"; set +a
  export DB_PASSWORD="${SERVICE_DB_PASSWORD:-$POSTGRES_PASSWORD}"
  mkdir -p "$run_directory"
  for entry in "${services[@]}"; do
    service="${entry%%:*}"
    java -Xmx192m -Xss512k -XX:+UseSerialGC -jar "$root/$service/target/$service.jar" >"$run_directory/$service.log" 2>&1 &
    echo $! >"$run_directory/$service.pid"
  done
  deadline=$((SECONDS + startup_timeout_seconds))
  for entry in "${services[@]}"; do
    until curl -sf "http://localhost:${entry##*:}/actuator/health/readiness" >/dev/null; do
      ((SECONDS < deadline)) || { echo "${entry%%:*} is not ready. See $run_directory" >&2; exit 1; }
      sleep 1
    done
  done
  echo "All services are ready. API: http://localhost:8080"
}

stop_services() {
  for entry in "${services[@]}"; do
    pid_file="$run_directory/${entry%%:*}.pid"
    [[ -f "$pid_file" ]] || continue
    pid="$(cat "$pid_file")"
    if ps -p "$pid" -o command= 2>/dev/null | grep -q "${entry%%:*}.jar"; then kill "$pid"; fi
    rm "$pid_file"
  done
}

case "${1:-}" in
  start) start_services ;;
  stop) stop_services ;;
  *) echo "Usage: $0 start|stop" >&2; exit 2 ;;
esac
