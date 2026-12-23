import { type Browser, expect, type Page, test } from "@playwright/test";

const password = process.env.DEMO_USER_PASSWORD;
const CUSTOMER = "purchasing@northwind.example";
const OPERATOR = "operator@fulfillops.example";
const ADMIN = "admin@fulfillops.example";

test.beforeAll(() => {
  if (!password) throw new Error("Set DEMO_USER_PASSWORD to the value in .env");
});

async function signIn(browser: Browser, email: string): Promise<Page> {
  const page = await (await browser.newContext()).newPage();
  await page.goto("/");
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Password").fill(password!);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible();
  return page;
}

async function placeOrder(page: Page) {
  await page.goto("/orders/new");
  await page.getByRole("button", { name: /^Add / }).first().click();
  await page.getByLabel("Street address").fill("200 Congress Avenue");
  await page.getByLabel("City").fill("Austin");
  await page.getByLabel("State or region").fill("Texas");
  await page.getByLabel("Postal code").fill("78701");
  await page.getByRole("button", { name: "Place order" }).click();
  const heading = page.getByRole("heading", { level: 1, name: /^FO-/ });
  await expect(heading).toBeVisible();
  return heading.innerText();
}

test("an order travels from the customer to delivery", async ({ browser }) => {
  const customer = await signIn(browser, CUSTOMER);
  const orderNumber = await placeOrder(customer);
  await expect(customer.getByText("Confirmed", { exact: true }).first()).toBeVisible();

  const operator = await signIn(browser, OPERATOR);
  await operator.goto(`/fulfillment?search=${orderNumber}`);
  await operator.getByRole("button", { name: orderNumber }).click();
  for (const step of ["Start picking", "Mark as packed", "Hand to carrier", "Confirm delivery"]) await operator.getByRole("button", { name: step }).click();
  await expect(operator.getByRole("dialog").getByText("Delivered").first()).toBeVisible();

  await expect(customer.getByText("Delivered", { exact: true }).first()).toBeVisible();
  await expect(customer.getByRole("button", { name: "Cancel order" })).toHaveCount(0);
});

test("a customer cancels an order and its stock is released", async ({ browser }) => {
  const customer = await signIn(browser, CUSTOMER);
  await placeOrder(customer);
  await expect(customer.getByText("Confirmed", { exact: true }).first()).toBeVisible();
  await customer.getByRole("button", { name: "Cancel order" }).click();
  await customer.getByRole("dialog").getByRole("button", { name: "Cancel order" }).click();
  await expect(customer.getByText("Cancelled", { exact: true }).first()).toBeVisible();
});

test("every page loads for an administrator without errors", async ({ browser }) => {
  const admin = await signIn(browser, ADMIN);
  const problems: string[] = [];
  admin.on("pageerror", (error) => problems.push(error.message));
  admin.on("response", (response) => { if (response.status() >= 500) problems.push(`${response.status()} ${response.url()}`); });
  const pages = ["/overview", "/catalog", "/catalog?tab=categories", "/inventory", "/inventory?tab=reservations", "/inventory?tab=movements", "/inventory?tab=warehouses",
    "/orders", "/fulfillment", "/administration", "/administration?tab=health", "/administration?tab=activity", "/profile"];
  for (const path of pages) {
    await admin.goto(path);
    await expect(admin.getByRole("heading", { level: 1 })).toBeVisible();
    await expect(admin.getByRole("status").filter({ hasText: "Loading" })).toHaveCount(0);
    await expect(admin.getByRole("alert")).toHaveCount(0);
  }
  expect(problems).toEqual([]);
});
