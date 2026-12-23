// 200 customers order the same item at once, but only 50 units exist. The runner then checks the stock.
import http from "k6/http";
import { BASE_URL, CUSTOMER, expectStatus, findProducts, jsonHeaders, orderBody, signIn, thresholds, uuid, writeSummary } from "./lib/api.js";

// This scenario is about correct stock, so only failures end the test. Latency is reported.
export const options = { thresholds: { ...thresholds, "http_req_duration{scenario:measured}": ["max>=0"] }, scenarios: { measured: { executor: "shared-iterations", vus: 100, iterations: 200, maxDuration: "60s" } } };
export function setup() {
  const token = signIn(CUSTOMER);
  return { token, id: findProducts(token, "bench-limited")[0].id };
}

export default function ({ token, id }) {
  expectStatus(http.post(`${BASE_URL}/orders`, orderBody(id), jsonHeaders(token, { "Idempotency-Key": uuid() }, "POST /orders")), 201);
}
export const handleSummary = writeSummary;
