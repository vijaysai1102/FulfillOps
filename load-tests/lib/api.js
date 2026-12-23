import http from "k6/http";
import { check, fail } from "k6";

export const BASE_URL = `${__ENV.API_URL || "http://localhost:8080"}/api/v1`;
export const CUSTOMER = "purchasing@northwind.example";
export const INVENTORY_MANAGER = "inventory@fulfillops.example";

export function signIn(email) {
  const response = http.post(`${BASE_URL}/auth/login`, JSON.stringify({ email, password: __ENV.DEMO_USER_PASSWORD }), jsonHeaders());
  if (response.status !== 200) fail(`Sign-in returned ${response.status}: ${response.body}`);
  return response.json("accessToken");
}

export function jsonHeaders(token, extra = {}, name) {
  return {
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}), ...extra },
    // One metric name per endpoint instead of one per URL.
    ...(name ? { tags: { name } } : {}),
  };
}

export function findProducts(token, search, size = 100) {
  const response = http.get(`${BASE_URL}/products?search=${search}&size=${size}`, jsonHeaders(token));
  const products = response.json("items");
  if (!products || products.length === 0) fail(`No products match ${search}. Load sql/benchmark-*.sql first.`);
  return products;
}

export const expectStatus = (response, ...allowed) => check(response, { "expected status": (result) => allowed.includes(result.status) });

export function orderBody(productId, quantity = 1) {
  return JSON.stringify({
    items: [{ productId, quantity }],
    shippingAddress: { recipient: "Load Test", addressLine: "1 Main Street", city: "Austin", region: "Texas", postalCode: "78701", country: "US" },
  });
}

export function uuid() {
  return "xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx".replace(/x/g, () => Math.floor(Math.random() * 16).toString(16));
}

/** Setup requests carry no "measured" tag, so they do not influence the reported numbers. */
export const thresholds = { "http_req_failed{scenario:measured}": ["rate<0.01"], "http_req_duration{scenario:measured}": ["p(95)<2000"], checks: ["rate>0.99"] };

export function writeSummary(data) {
  const duration = data.metrics["http_req_duration{scenario:measured}"].values;
  const failed = data.metrics["http_req_failed{scenario:measured}"].values;
  const requests = failed.passes + failed.fails;
  const seconds = Number(__ENV.MEASURED_SECONDS || 0) || null;
  const summary = {
    requests, failureRate: failed.rate, averageMs: duration.avg, medianMs: duration.med, p95Ms: duration["p(95)"], maxMs: duration.max,
    requestsPerSecond: seconds ? requests / seconds : null, checksPassedRate: data.metrics.checks.values.rate,
  };
  const output = { stdout: `${JSON.stringify(summary)}\n` };
  if (__ENV.RESULT_FILE) output[__ENV.RESULT_FILE] = JSON.stringify(summary, null, 2);
  return output;
}
