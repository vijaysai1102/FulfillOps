import { useQuery, type UseQueryResult } from "@tanstack/react-query";
import { AlertTriangle } from "lucide-react";
import { type ReactNode, useState } from "react";
import { Link } from "react-router";
import { CategoryBars, SeriesColumns } from "../components/charts";
import { DataTable } from "../components/DataTable";
import { Empty, ErrorMessage, Loading, PageHeader, Panel, Select } from "../components/ui";
import { api, query } from "../lib/api";
import { formatDuration, formatMoney, formatNumber, humanize } from "../lib/format";
import { useSession } from "../lib/session";
import {
  type FulfillmentReport, type InventoryReport, ORDER_STATUSES, type OrderReport, type Page, SHIPMENT_STATUSES, type Stock,
} from "../lib/types";

const REFRESH_MS = 15_000;
const HOUR_MS = 3_600_000;
const RANGES = [
  { hours: 24, label: "Last 24 hours" },
  { hours: 24 * 7, label: "Last 7 days" },
  { hours: 24 * 30, label: "Last 30 days" },
];
const LOW_STOCK_PREVIEW = 6;

export default function OverviewPage() {
  const { can } = useSession();
  const [hours, setHours] = useState(24);
  const orders = useQuery({
    queryKey: ["reports", "orders", hours],
    queryFn: () => api<OrderReport>(`/reports/order-summary${query({ from: new Date(Date.now() - hours * HOUR_MS).toISOString() })}`),
    refetchInterval: REFRESH_MS,
  });
  const inventory = useQuery({ queryKey: ["reports", "inventory"], queryFn: () => api<InventoryReport>("/reports/inventory-summary"), refetchInterval: REFRESH_MS });
  const fulfillment = useQuery({
    queryKey: ["reports", "fulfillment"], queryFn: () => api<FulfillmentReport>("/reports/fulfillment-summary"),
    refetchInterval: REFRESH_MS, enabled: can("fulfillment:read"),
  });
  const lowStock = useQuery({
    queryKey: ["inventory", "low-stock-preview"], refetchInterval: REFRESH_MS,
    queryFn: () => api<Page<Stock>>(`/inventory${query({ lowStock: true, size: LOW_STOCK_PREVIEW, sort: "available,asc" })}`),
  });

  return (
    <>
      <PageHeader title="Overview" description="Live figures from the order, inventory and fulfillment services" actions={
        <Select aria-label="Order period" value={hours} onChange={(event) => setHours(Number(event.target.value))}>
          {RANGES.map((range) => <option key={range.hours} value={range.hours}>{range.label}</option>)}
        </Select>
      } />
      <Section result={orders}>{(report) => <OrderSection report={report} inventory={inventory.data} />}</Section>
      <div className="mt-4 grid gap-4 xl:grid-cols-3">
        <Section result={inventory}>{(report) => (
          <Panel title="Stock by warehouse">
            <DataTable caption="Stock by warehouse" rows={report.warehouses} rowKey={(row) => row.warehouseId} columns={[
              { header: "Warehouse", cell: (row) => <span className="font-medium whitespace-nowrap">{row.warehouseCode}</span> },
              { header: "Available", numeric: true, cell: (row) => formatNumber(row.available) },
              { header: "Reserved", numeric: true, cell: (row) => formatNumber(row.reserved) },
              { header: "Low stock", numeric: true, cell: (row) => formatNumber(row.lowStockItems) }]} />
          </Panel>
        )}</Section>
        {can("fulfillment:read") && <Section result={fulfillment}>{(report) => (
          <CategoryBars title="Fulfillment progress (all shipments)" labelHeader="Shipment status" rows={countRows(SHIPMENT_STATUSES, report.statusCounts)} />
        )}</Section>}
        <LowStockPanel result={lowStock} total={inventory.data?.lowStockItems} />
      </div>
    </>
  );
}

function Section<T>({ result, children }: { result: UseQueryResult<T>; children: (data: T) => ReactNode }) {
  if (result.isPending) return <Panel><Loading /></Panel>;
  if (result.isError) return <Panel><ErrorMessage error={result.error} onRetry={() => void result.refetch()} /></Panel>;
  return children(result.data);
}

function OrderSection({ report, inventory }: { report: OrderReport; inventory?: InventoryReport }) {
  const trend = report.trend.map((point) => ({ ...point, label: formatBucket(point.bucket, report.bucketSize) }));
  return (
    <>
      <dl className="mb-4 grid grid-cols-2 gap-px overflow-hidden rounded-lg border border-line bg-line xl:grid-cols-4">
        <Figure label="Orders" value={formatNumber(report.totalOrders)} note="placed in this period" />
        <Figure label="Active order value" value={formatMoney(report.orderValue)} note="excludes failed and cancelled" />
        <Figure label="Time to confirm" value={formatDuration(report.averageConfirmationSeconds)} note={`average, p95 ${formatDuration(report.p95ConfirmationSeconds)}`} />
        <Figure label="Low-stock items" value={inventory ? formatNumber(inventory.lowStockItems) : "…"} note={inventory ? `${formatNumber(inventory.activeReservations)} active reservations` : ""} />
      </dl>
      <div className="grid gap-4 xl:grid-cols-[2fr_1fr]">
        <SeriesColumns title={`Orders per ${report.bucketSize}, by current outcome`} labelKey="label" labelHeader="Time" rows={trend} series={[
          { key: "created", label: "Placed", color: "var(--series-1)" }, { key: "unsuccessful", label: "Cancelled or failed", color: "var(--series-2)" },
          { key: "completed", label: "Delivered", color: "var(--series-3)" }]} />
        <CategoryBars title="Orders by status" labelHeader="Order status" rows={countRows(ORDER_STATUSES, report.statusCounts)} />
      </div>
    </>
  );
}

const Figure = ({ label, value, note }: { label: string; value: string; note: string }) => (
  <div className="bg-surface p-4"><dt className="text-muted">{label}</dt><dd className="mt-1 text-2xl font-semibold">{value}</dd><dd className="text-xs text-muted">{note}</dd></div>
);

function LowStockPanel({ result, total }: { result: UseQueryResult<Page<Stock>>; total?: number }) {
  return (
    <Panel title="Low-stock alerts" actions={<Link className="font-medium text-accent hover:underline" to="/inventory?lowStock=true">View all{total ? ` ${total}` : ""}</Link>}>
      {result.isPending ? <Loading /> : result.isError ? <ErrorMessage error={result.error} /> : result.data.items.length === 0 ? <Empty>All items are above their reorder level</Empty> : (
        <ul className="divide-y divide-line">
          {result.data.items.map((stock) => (
            <li key={stock.id} className="flex items-center gap-3 px-4 py-2">
              <AlertTriangle aria-hidden className="size-4 shrink-0 text-warn" />
              <span className="min-w-0 flex-1 truncate font-medium">{stock.sku}<span className="ml-2 font-normal text-muted">{stock.warehouseCode}</span></span>
              <span className="tabular-nums">{stock.available} left<span className="text-muted"> / reorder at {stock.reorderThreshold}</span></span>
            </li>
          ))}
        </ul>
      )}
    </Panel>
  );
}

/** Keeps workflow order and drops statuses that have no rows. */
function countRows<S extends string>(order: readonly S[], counts: { status: S; count: number }[]) {
  return order.flatMap((status) => {
    const match = counts.find((item) => item.status === status);
    return match ? [{ label: humanize(status), count: match.count }] : [];
  });
}

function formatBucket(bucket: string, size: "hour" | "day") {
  return new Intl.DateTimeFormat("en-US", size === "hour" ? { month: "short", day: "numeric", hour: "numeric" } : { month: "short", day: "numeric", timeZone: "UTC" }).format(new Date(bucket));
}
