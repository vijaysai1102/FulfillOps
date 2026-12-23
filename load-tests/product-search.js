// Searches with random terms, so almost every request misses the cache and reaches PostgreSQL.
import http from "k6/http";
import { BASE_URL, CUSTOMER, expectStatus, jsonHeaders, signIn, thresholds, writeSummary } from "./lib/api.js";

export const options = { thresholds, scenarios: { measured: { executor: "constant-vus", vus: Number(__ENV.VUS || 20), duration: __ENV.DURATION || "30s" } } };
export const setup = () => ({ token: signIn(CUSTOMER) });

export default function ({ token }) {
  const term = String(Math.floor(Math.random() * 50_000)).padStart(6, "0").slice(0, 5);
  expectStatus(http.get(`${BASE_URL}/products?search=bench-${term}&size=20`, jsonHeaders(token, {}, "GET /products?search")), 200);
}
export const handleSummary = writeSummary;
