// Creates demo orders through the public API, so that every figure on the dashboard comes from real processing.
// Usage: node --env-file=.env scripts/seed-demo.mjs [orderCount]
const BASE_URL = process.env.API_URL ?? "http://localhost:8080/api/v1";
const PASSWORD = process.env.DEMO_USER_PASSWORD;
const ORDER_COUNT = Number(process.argv[2] ?? 40);
const CUSTOMERS = ["purchasing@northwind.example", "supplies@contoso.example"];
const OPERATOR = "operator@fulfillops.example";
const MAX_LINES = 3;
const MAX_QUANTITY = 4;
const PARALLEL_ORDERS = 4;
const SETTLE_TIMEOUT_MS = 60_000;
const STEPS = ["PICKING", "PACKED", "SHIPPED", "DELIVERED"];
const ADDRESSES = [
  { recipient: "Receiving Dock 4", addressLine: "1201 Third Avenue", city: "Seattle", region: "Washington", postalCode: "98101", country: "US" },
  { recipient: "Facilities Team", addressLine: "233 South Wacker Drive", city: "Chicago", region: "Illinois", postalCode: "60606", country: "US" },
  { recipient: "Office Services", addressLine: "200 Congress Avenue", city: "Austin", region: "Texas", postalCode: "78701", country: "US" },
];

if (!PASSWORD) throw new Error("DEMO_USER_PASSWORD is not set. Run with --env-file=.env");

// A fixed seed makes repeated runs produce the same mix of orders.
let randomState = 20_260;
const random = (limit) => {
  randomState = (randomState * 48_271) % 2_147_483_647;
  return randomState % limit;
};
const sleep = (milliseconds) => new Promise((resolve) => setTimeout(resolve, milliseconds));

async function call(token, method, path, body, headers = {}) {
  for (;;) {
    const response = await fetch(BASE_URL + path, {
      method, body: body && JSON.stringify(body),
      headers: { "Content-Type": "application/json", ...(token && { Authorization: `Bearer ${token}` }), ...headers },
    });
    if (response.status === 429) {
      await sleep(1_000);
      continue;
    }
    const result = await response.json();
    if (!response.ok) throw new Error(`${method} ${path} returned ${response.status}: ${result.message}`);
    return result;
  }
}
const login = async (email) => (await call(null, "POST", "/auth/login", { email, password: PASSWORD })).accessToken;

async function settledOrder(token, id) {
  const deadline = Date.now() + SETTLE_TIMEOUT_MS;
  while (Date.now() < deadline) {
    const order = await call(token, "GET", `/orders/${id}`);
    if (!["PENDING", "RESERVING_INVENTORY"].includes(order.status)) return order;
    await sleep(250);
  }
  throw new Error(`Order ${id} did not settle. Are Kafka and all services running?`);
}

async function shipmentFor(token, order) {
  const deadline = Date.now() + SETTLE_TIMEOUT_MS;
  while (Date.now() < deadline) {
    const { items } = await call(token, "GET", `/shipments?search=${order.orderNumber}`);
    if (items[0]) return items[0];
    await sleep(250);
  }
  throw new Error(`No shipment appeared for ${order.orderNumber}`);
}

const operator = await login(OPERATOR);
const customers = await Promise.all(CUSTOMERS.map(login));
const { items: products } = await call(customers[0], "GET", "/products?status=ACTIVE&size=100");
const outcomes = {};

// Everything random is decided before the parallel part, so timing cannot change the result.
const plans = Array.from({ length: ORDER_COUNT }, (_, index) => ({
  fate: index % 10,
  customer: customers[index % customers.length],
  body: {
    items: [...new Set(Array.from({ length: 1 + random(MAX_LINES) }, () => products[random(products.length)].id))]
      .map((productId) => ({ productId, quantity: 1 + random(MAX_QUANTITY) })),
    shippingAddress: ADDRESSES[random(ADDRESSES.length)],
  },
}));

// Out of every ten orders: one is cancelled, one fails in the warehouse, the rest stop at different steps.
const CANCELLED_FATE = 3;
const FAILED_FATE = 7;
const COMPLETED_STEPS_BY_FATE = [0, 4, 4, 0, 1, 4, 2, 0, 3, 4];

async function run({ fate, customer, body }) {
  const placed = await call(customer, "POST", "/orders", body, { "Idempotency-Key": crypto.randomUUID() });
  const order = await settledOrder(customer, placed.id);
  outcomes[order.status] = (outcomes[order.status] ?? 0) + 1;
  if (order.status !== "CONFIRMED") return;

  const shipment = await shipmentFor(operator, order);
  const moveTo = (status, note) => call(operator, "PATCH", `/shipments/${shipment.id}/status`, { status, note });
  if (fate === CANCELLED_FATE) await call(customer, "POST", `/orders/${order.id}/cancel`, { reason: "Ordered by mistake" });
  else if (fate === FAILED_FATE) await moveTo("FAILED", "Item damaged during picking");
  else for (const status of STEPS.slice(0, COMPLETED_STEPS_BY_FATE[fate])) await moveTo(status);
}

async function worker() {
  for (let plan = plans.shift(); plan; plan = plans.shift()) await run(plan);
}
await Promise.all(Array.from({ length: PARALLEL_ORDERS }, worker));
console.log(`Created ${ORDER_COUNT} orders. Status after reservation:`, outcomes);
