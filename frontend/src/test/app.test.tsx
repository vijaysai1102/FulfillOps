import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { App } from "../App";
import { storeSession } from "../lib/api";
import { fakeApi, page, sessionWith } from "./fakeApi";

const product = { id: "p1", sku: "ELC-1", name: "Scanner", description: "", categoryId: "c1", categoryName: "Electronics", price: 274, currency: "USD", status: "ACTIVE", updatedAt: "2026-01-01T00:00:00Z", version: 3 };
const order = {
  id: "o1", orderNumber: "FO-1", customerId: "user-1", customerEmail: "avery@test.example", status: "CONFIRMED", paymentStatus: "AUTHORIZED", currency: "USD", totalAmount: 548,
  shippingAddress: { recipient: "Avery", addressLine: "1 Main", city: "Austin", region: "Texas", postalCode: "73301", country: "US" },
  items: [{ productId: "p1", sku: "ELC-1", name: "Scanner", unitPrice: 274, quantity: 2, lineTotal: 548 }], cancellable: true, correlationId: "trace-1", createdAt: "2026-01-01T00:00:00Z", updatedAt: "2026-01-01T00:00:00Z",
};
const timeline = { orderId: "o1", correlationId: "trace-1", sagaStep: "AWAITING_FULFILLMENT", sagaAttempts: 0, entries: [{ eventType: "InventoryReserved", fromStatus: "RESERVING_INVENTORY", toStatus: "CONFIRMED", detail: "Stock reserved in NJ-EDISON", actor: "system", occurredAt: "2026-01-01T00:00:01Z" }] };

function open(path: string) {
  window.history.replaceState(null, "", path);
  render(<App />);
}

describe("application", () => {
  it("signs in and shows only the navigation the role allows", async () => {
    fakeApi({ "POST /auth/login": () => ({ body: sessionWith("order:create") }), "GET /orders": () => ({ body: page([]) }) });
    open("/");
    await userEvent.type(screen.getByLabelText("Email"), "avery@test.example");
    await userEvent.type(screen.getByLabelText("Password"), "secret-password");
    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));

    const navigation = await screen.findByRole("navigation", { name: "Main" });
    expect(within(navigation).getByText("Orders")).toBeInTheDocument();
    expect(within(navigation).queryByText("Administration")).not.toBeInTheDocument();
    expect(await screen.findByText("No orders match these filters")).toBeInTheDocument();
  });

  it("shows a failed sign-in", async () => {
    fakeApi({ "POST /auth/login": () => ({ status: 401, body: { message: "Email or password is incorrect" } }) });
    open("/");
    await userEvent.type(screen.getByLabelText("Email"), "a@test.example");
    await userEvent.type(screen.getByLabelText("Password"), "wrong");
    await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Email or password is incorrect");
  });

  it("blocks pages the role may not open", async () => {
    storeSession(sessionWith("order:create"));
    fakeApi({});
    open("/administration");
    expect(await screen.findByText(/does not include access/)).toBeInTheDocument();
  });

  it("updates a product with its version and shows server validation", async () => {
    storeSession(sessionWith("product:write"));
    const requests = fakeApi({
      "GET /products": () => ({ body: page([product]) }), "GET /categories": () => ({ body: [{ id: "c1", name: "Electronics", description: "" }] }),
      "PUT /products/p1": () => ({ status: 400, body: { message: "Invalid fields", fieldErrors: { price: "must be lower" } } }),
    });
    open("/catalog");
    await userEvent.click(await screen.findByRole("button", { name: "Edit Scanner" }));
    const price = await screen.findByLabelText("Price (USD)");
    await userEvent.clear(price);
    await userEvent.type(price, "300");
    await userEvent.click(screen.getByRole("button", { name: "Save product" }));

    expect(await screen.findByText("must be lower")).toBeInTheDocument();
    expect(price).toBeInvalid();
    expect(requests.find((request) => request.method === "PUT")?.body).toMatchObject({ price: 300, version: 3 });
  });

  it("reuses the idempotency key when the same order is submitted again", async () => {
    storeSession(sessionWith("order:create"));
    let attempts = 0;
    const requests = fakeApi({
      "GET /products": () => ({ body: page([product]) }), "GET /orders/o1": () => ({ body: order }), "GET /orders/o1/timeline": () => ({ body: timeline }), "GET /orders": () => ({ body: page([]) }),
      "POST /orders": () => (++attempts === 1 ? { status: 503, body: { message: "Prices cannot be checked" } } : { status: 201, body: order }),
    });
    open("/orders/new");
    await userEvent.click(await screen.findByRole("button", { name: "Add Scanner" }));
    for (const [label, value] of [["Street address", "1 Main"], ["City", "Austin"], ["State or region", "Texas"], ["Postal code", "73301"]] as const) await userEvent.type(screen.getByLabelText(label), value);
    await userEvent.click(screen.getByRole("button", { name: "Place order" }));
    await screen.findByText("Prices cannot be checked");
    await userEvent.click(screen.getByRole("button", { name: "Place order" }));

    expect(await screen.findByRole("heading", { name: "FO-1" })).toBeInTheDocument();
    const keys = requests.filter((request) => request.method === "POST").map((request) => request.headers["Idempotency-Key"]);
    expect(keys).toHaveLength(2);
    expect(keys[0]).toBe(keys[1]);
  });

  it("cancels an order only after confirmation", async () => {
    storeSession(sessionWith("order:create"));
    const requests = fakeApi({ "GET /orders/o1": () => ({ body: order }), "GET /orders/o1/timeline": () => ({ body: timeline }), "POST /orders/o1/cancel": () => ({ body: { ...order, status: "CANCELLATION_PENDING" } }) });
    open("/orders/o1");
    expect(await screen.findByText("Stock reserved in NJ-EDISON")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Cancel order" }));
    expect(requests.some((request) => request.method === "POST")).toBe(false);
    await userEvent.type(screen.getByLabelText("Reason"), "Changed plans");
    await userEvent.click(within(screen.getByRole("dialog")).getByRole("button", { name: "Cancel order" }));
    await waitFor(() => expect(requests.find((request) => request.method === "POST")?.body).toEqual({ reason: "Changed plans" }));
  });

  it("moves a shipment to the next step", async () => {
    storeSession(sessionWith("fulfillment:read", "fulfillment:write"));
    const shipment = { id: "s1", orderId: "o1", orderNumber: "FO-1", warehouseCode: "NJ-EDISON", status: "PENDING", shippingAddress: order.shippingAddress, items: [{ sku: "ELC-1", name: "Scanner", quantity: 2 }], createdAt: order.createdAt, updatedAt: order.createdAt };
    const requests = fakeApi({
      "GET /shipments": () => ({ body: page([shipment]) }), "GET /shipments/s1": () => ({ body: { shipment, history: [] } }),
      "PATCH /shipments/s1/status": () => ({ body: { shipment: { ...shipment, status: "PICKING" }, history: [] } }),
    });
    open("/fulfillment");
    await userEvent.click(await screen.findByRole("button", { name: "FO-1" }));
    await userEvent.click(await screen.findByRole("button", { name: "Start picking" }));
    expect(await screen.findByRole("button", { name: "Mark as packed" })).toBeInTheDocument();
    expect(requests.find((request) => request.method === "PATCH")?.body).toEqual({ status: "PICKING" });
  });

  it("filters low stock and pages through results", async () => {
    storeSession(sessionWith("inventory:read"));
    const stock = { id: "st1", sku: "ELC-1", warehouseId: "w1", warehouseCode: "NJ-EDISON", available: 3, reserved: 1, onHand: 4, reorderThreshold: 10, lowStock: true, updatedAt: order.createdAt };
    const requests = fakeApi({ "GET /inventory": () => ({ body: page([stock], 40) }), "GET /warehouses": () => ({ body: [] }) });
    open("/inventory");
    expect(await screen.findByText("Low stock")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Next page" }));
    await waitFor(() => expect(requests.at(-1)?.path).toContain("page=1"));
    await userEvent.click(screen.getByRole("checkbox", { name: "Low stock only" }));
    await waitFor(() => expect(requests.at(-1)?.path).toMatch(/lowStock=true.*page=0/));
  });

  it("offers chart values as a table", async () => {
    storeSession(sessionWith("report:read", "inventory:read"));
    fakeApi({
      "GET /reports/order-summary": () => ({ body: { from: "", to: "", bucketSize: "hour", totalOrders: 12, orderValue: 900, averageConfirmationSeconds: 0.4, p95ConfirmationSeconds: 0.9, statusCounts: [{ status: "DELIVERED", count: 12 }], trend: [] } }),
      "GET /reports/inventory-summary": () => ({ body: { totalAvailable: 10, totalReserved: 2, lowStockItems: 1, activeReservations: 1, warehouses: [] } }), "GET /inventory": () => ({ body: page([]) }),
    });
    open("/overview");
    await userEvent.click(await screen.findByRole("button", { name: "Show table" }));
    expect(screen.getByRole("cell", { name: "Delivered" })).toBeInTheDocument();
    expect(screen.getByText("400 ms")).toBeInTheDocument();
  });

  it("shows user management and service health", async () => {
    storeSession(sessionWith("user:manage", "system:read"));
    const user = { ...sessionWith().user, id: "user-2", fullName: "Riley Chen", roles: ["CUSTOMER"] };
    const requests = fakeApi({
      "GET /users": () => ({ body: page([user]) }), "GET /roles": () => ({ body: [{ name: "CUSTOMER", description: "", permissions: [] }, { name: "INVENTORY_MANAGER", description: "", permissions: [] }] }),
      "PUT /users/user-2/roles": () => ({ body: user }), "GET /system/health": () => ({ body: [{ service: "order-service", status: "DOWN", responseTimeMs: 5 }] }),
    });
    open("/administration");
    await userEvent.click(await screen.findByRole("button", { name: "Manage Riley Chen" }));
    await userEvent.click(await screen.findByRole("checkbox", { name: /Inventory manager/ }));
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));
    await waitFor(() => expect(requests.find((request) => request.method === "PUT")?.body).toEqual({ roles: ["CUSTOMER", "INVENTORY_MANAGER"] }));
    await userEvent.click(screen.getByRole("button", { name: "System health" }));
    expect(await screen.findByText("Down")).toBeInTheDocument();
  });
});
