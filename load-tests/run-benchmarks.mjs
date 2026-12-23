// Runs k6 scenarios and measures what k6 cannot see: order completion time, consumer lag and final stock.
// Usage: node --env-file=.env load-tests/run-benchmarks.mjs <scenario>[:label] ...
import { spawn } from "node:child_process";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const DIRECTORY = dirname(fileURLToPath(import.meta.url));
const API = process.env.API_URL ?? "http://localhost:8080";
const K6 = process.env.K6 ?? "k6";
const DURATION_SECONDS = Number(process.env.BENCHMARK_SECONDS ?? 30);
const METRIC_URLS = { inventory: "http://localhost:8083", order: "http://localhost:8084", fulfillment: "http://localhost:8085" };
const DRAIN_TIMEOUT_MS = 120_000;
const LIMITED_STOCK = 50;
const ORDER_SCENARIOS = ["order-creation", "concurrent-orders"];
const UNSETTLED = ["PENDING", "RESERVING_INVENTORY"];
const sleep = (milliseconds) => new Promise((resolve) => setTimeout(resolve, milliseconds));

const signIn = async () => {
  const response = await fetch(`${API}/api/v1/auth/login`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email: "admin@fulfillops.example", password: process.env.DEMO_USER_PASSWORD }) });
  if (!response.ok) throw new Error(`Sign-in returned ${response.status}`);
  return (await response.json()).accessToken;
};
const get = async (token, path) => {
  const response = await fetch(`${API}/api/v1${path}`, { headers: { Authorization: `Bearer ${token}` } });
  if (!response.ok) throw new Error(`${path} returned ${response.status}`);
  return response.json();
};

/** Events wait in two places: in the outbox before publishing, and in Kafka before consumption. */
async function sampleBacklog() {
  const pages = await Promise.all(Object.values(METRIC_URLS).map(async (url) => (await fetch(`${url}/actuator/prometheus`)).text()));
  const sum = (metric) => pages.flatMap((page) => [...page.matchAll(new RegExp(`^${metric}\\{.*\\} (\\S+)$`, "gm"))])
    .map((match) => Number(match[1])).filter(Number.isFinite).reduce((total, value) => total + value, 0);
  return { consumerLag: sum("kafka_consumer_fetch_manager_records_lag"), outboxPending: sum("fulfillops_outbox_pending") };
}

const summarize = (samples, name) => ({
  maximum: Math.max(...samples.map((sample) => sample[name])),
  average: samples.reduce((sum, sample) => sum + sample[name], 0) / samples.length,
});

function runK6(scenario, resultFile) {
  const child = spawn(K6, ["run", "--quiet", "-e", `RESULT_FILE=${resultFile.replaceAll("\\", "/")}`, "-e", `DURATION=${DURATION_SECONDS}s`,
    "-e", `MEASURED_SECONDS=${scenario === "concurrent-orders" ? 0 : DURATION_SECONDS}`, join(DIRECTORY, `${scenario}.js`)], { stdio: ["ignore", "inherit", "inherit"] });
  return new Promise((resolve, reject) => {
    child.on("error", reject);
    child.on("exit", (code) => (code === 0 ? resolve() : reject(new Error(`${scenario}: k6 ended with code ${code}. A threshold failed or the setup is wrong.`))));
  });
}

async function measureCompletion(token, from) {
  const started = Date.now();
  const to = new Date().toISOString();
  for (;;) {
    const report = await get(token, `/reports/order-summary?from=${from}&to=${to}`);
    const waiting = report.statusCounts.filter((item) => UNSETTLED.includes(item.status)).reduce((sum, item) => sum + item.count, 0);
    if (waiting === 0) {
      return { orders: report.totalOrders, statusCounts: Object.fromEntries(report.statusCounts.map((item) => [item.status, item.count])),
        averageConfirmationSeconds: report.averageConfirmationSeconds, p95ConfirmationSeconds: report.p95ConfirmationSeconds, secondsToDrainAfterLoad: (Date.now() - started) / 1000 };
    }
    if (Date.now() - started > DRAIN_TIMEOUT_MS) throw new Error(`${waiting} orders are still waiting`);
    await sleep(250);
  }
}

async function checkLimitedStock(token, statusCounts) {
  const { items } = await get(token, "/inventory?search=BENCH-LIMITED");
  const [{ available, reserved }] = items;
  const correct = available === 0 && reserved === LIMITED_STOCK && statusCounts.CONFIRMED === LIMITED_STOCK;
  if (!correct) throw new Error(`Stock is wrong: ${JSON.stringify({ available, reserved, statusCounts })}`);
  return { startingStock: LIMITED_STOCK, available, reserved, oversold: false };
}

async function benchmark(argument) {
  const [scenario, label = scenario] = argument.split(":");
  const token = await signIn();
  const resultFile = join(DIRECTORY, "results", `${label}.json`);
  const from = new Date().toISOString();
  const samples = [];
  let running = true;
  const sampler = (async () => {
    while (running && ORDER_SCENARIOS.includes(scenario)) {
      samples.push(await sampleBacklog());
      await sleep(500);
    }
  })();
  try {
    await runK6(scenario, resultFile);
  } finally {
    running = false;
    await sampler;
  }
  const result = { scenario, label, measuredAt: from, durationSeconds: DURATION_SECONDS, ...(scenario === "order-creation" && { ordersPerSecond: Number(process.env.RATE ?? 20) }), http: JSON.parse(readFileSync(resultFile, "utf8")) };
  if (ORDER_SCENARIOS.includes(scenario)) {
    result.processing = await measureCompletion(token, from);
    result.consumerLag = summarize(samples, "consumerLag");
    result.outboxPending = summarize(samples, "outboxPending");
  }
  if (scenario === "order-creation" && result.processing.statusCounts.CONFIRMED !== result.processing.orders) {
    throw new Error(`Not every order was confirmed: ${JSON.stringify(result.processing.statusCounts)}`);
  }
  if (scenario === "concurrent-orders") result.stock = await checkLimitedStock(token, result.processing.statusCounts);
  writeFileSync(resultFile, `${JSON.stringify(result, null, 2)}\n`);
  console.log(JSON.stringify(result));
}

mkdirSync(join(DIRECTORY, "results"), { recursive: true });
// One after another: parallel scenarios would compete for the same processors and distort each other.
for (const argument of process.argv.slice(2)) await benchmark(argument);
