// Reserves stock directly. Ten SKUs shared by all users produce real row-lock contention.
import http from "k6/http";
import { BASE_URL, expectStatus, INVENTORY_MANAGER, jsonHeaders, signIn, thresholds, uuid, writeSummary } from "./lib/api.js";

const CONTENDED_SKUS = 10;
export const options = { thresholds, scenarios: { measured: { executor: "constant-vus", vus: Number(__ENV.VUS || 20), duration: __ENV.DURATION || "30s" } } };
export const setup = () => ({ token: signIn(INVENTORY_MANAGER) });

export default function ({ token }) {
  const sku = `BENCH-${String(1 + Math.floor(Math.random() * CONTENDED_SKUS)).padStart(6, "0")}`;
  const body = JSON.stringify({ referenceId: uuid(), lines: [{ sku, quantity: 1 }] });
  expectStatus(http.post(`${BASE_URL}/inventory/reservations`, body, jsonHeaders(token, {}, "POST /inventory/reservations")), 201, 200);
}
export const handleSummary = writeSummary;
