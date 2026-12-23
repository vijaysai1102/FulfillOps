// Reads the same 100 products again and again. Run it once with the cache and once with CATALOG_CACHE_ENABLED=false.
import http from "k6/http";
import { BASE_URL, CUSTOMER, expectStatus, findProducts, jsonHeaders, signIn, thresholds, writeSummary } from "./lib/api.js";

export const options = { thresholds, scenarios: { measured: { executor: "constant-vus", vus: Number(__ENV.VUS || 20), duration: __ENV.DURATION || "30s" } } };
export function setup() {
  const token = signIn(CUSTOMER);
  return { token, ids: findProducts(token, "bench-0000").map((product) => product.id) };
}

export default function ({ token, ids }) {
  const id = ids[Math.floor(Math.random() * ids.length)];
  expectStatus(http.get(`${BASE_URL}/products/${id}`, jsonHeaders(token, {}, "GET /products/{id}")), 200);
}
export const handleSummary = writeSummary;
