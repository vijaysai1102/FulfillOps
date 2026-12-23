// Places orders at a fixed rate. The response returns before the saga runs, so completion time is measured separately.
import http from "k6/http";
import { BASE_URL, CUSTOMER, expectStatus, findProducts, jsonHeaders, orderBody, signIn, thresholds, uuid, writeSummary } from "./lib/api.js";

export const options = {
  thresholds,
  scenarios: { measured: { executor: "constant-arrival-rate", rate: Number(__ENV.RATE || 20), timeUnit: "1s", duration: __ENV.DURATION || "30s", preAllocatedVUs: 50, maxVUs: 200 } },
};
export function setup() {
  const token = signIn(CUSTOMER);
  return { token, ids: findProducts(token, "bench-0000").map((product) => product.id) };
}

export default function ({ token, ids }) {
  const id = ids[Math.floor(Math.random() * ids.length)];
  expectStatus(http.post(`${BASE_URL}/orders`, orderBody(id), jsonHeaders(token, { "Idempotency-Key": uuid() }, "POST /orders")), 201);
}
export const handleSummary = writeSummary;
