import { describe, expect, it } from "vitest";
import { formatDuration, formatMoney, formatSigned, humanize } from "../lib/format";
import { refreshInterval } from "../pages/OrderDetailPage";

describe("formatting", () => {
  it.each([["RESERVING_INVENTORY", "Reserving inventory"], ["OrderShipped", "Order shipped"], ["orders", "Orders"]])("humanizes %s", (input, expected) => expect(humanize(input)).toBe(expected));
  it.each([[undefined, "No data"], [0.25, "250 ms"], [12.34, "12.3 s"], [90, "1.5 min"], [7200, "2.0 h"]])("formats duration %s", (input, expected) => expect(formatDuration(input)).toBe(expected));
  it("formats money and signed numbers", () => {
    expect(formatMoney(1234.5)).toBe("$1,234.50");
    expect([formatSigned(5), formatSigned(-5), formatSigned(0)]).toEqual(["+5", "-5", "0"]);
  });
  it("polls only while an order can still change", () => {
    expect(refreshInterval("RESERVING_INVENTORY")).toBe(1000);
    expect(refreshInterval("PROCESSING")).toBe(5000);
    expect(refreshInterval("DELIVERED")).toBe(false);
  });
});
