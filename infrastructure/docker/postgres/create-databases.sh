#!/bin/sh
# Gives every service its own database and login, so no service can read another service's tables.
set -eu
for service in identity catalog inventory order fulfillment; do
  psql -v ON_ERROR_STOP=1 -v password="$SERVICE_DB_PASSWORD" --username "$POSTGRES_USER" --dbname postgres <<SQL
CREATE ROLE ${service}_user LOGIN PASSWORD :'password';
CREATE DATABASE ${service}_db OWNER ${service}_user;
REVOKE CONNECT ON DATABASE ${service}_db FROM PUBLIC;
SQL
done
