import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useState } from "react";
import { Link, useParams } from "react-router";
import { DataTable } from "../components/DataTable";
import { Button, ConfirmDialog, ErrorMessage, Field, Input, Loading, PageHeader, Panel, StatusBadge } from "../components/ui";
import { api } from "../lib/api";
import { formatDateTime, formatMoney, formatNumber, humanize } from "../lib/format";
import { useSession } from "../lib/session";
import type { Order, OrderStatus, Timeline } from "../lib/types";

const FAST_REFRESH_MS = 1_000;
const SLOW_REFRESH_MS = 5_000;
const WAITING_FOR_EVENT: OrderStatus[] = ["PENDING", "RESERVING_INVENTORY", "CANCELLATION_PENDING"];
const FINISHED: OrderStatus[] = ["DELIVERED", "CANCELLED"];

/** Polls quickly while an event is expected and stops once the order cannot change any more. */
export function refreshInterval(status?: OrderStatus) {
  if (!status) return false;
  if (WAITING_FOR_EVENT.includes(status)) return FAST_REFRESH_MS;
  return FINISHED.includes(status) ? false : SLOW_REFRESH_MS;
}

export default function OrderDetailPage() {
  const { orderId } = useParams();
  const { can, user } = useSession();
  const queryClient = useQueryClient();
  const [confirming, setConfirming] = useState(false);
  const [reason, setReason] = useState("");
  const order = useQuery({ queryKey: ["order", orderId], queryFn: () => api<Order>(`/orders/${orderId}`), refetchInterval: (current) => refreshInterval(current.state.data?.status) });
  const timeline = useQuery({ queryKey: ["order", orderId, "timeline", order.data?.status], queryFn: () => api<Timeline>(`/orders/${orderId}/timeline`), enabled: !!order.data, refetchInterval: refreshInterval(order.data?.status), placeholderData: (previous) => previous });
  const cancel = useMutation({
    mutationFn: () => api<Order>(`/orders/${orderId}/cancel`, { method: "POST", body: { reason } }),
    onSuccess: async () => { setConfirming(false); await queryClient.invalidateQueries({ queryKey: ["order", orderId] }); },
  });
  if (order.isPending) return <Loading label="Loading order" />;
  if (order.isError) return <ErrorMessage error={order.error} onRetry={() => void order.refetch()} />;
  const data = order.data;
  const mayCancel = data.cancellable && (can("order:cancel-all") || data.customerId === user?.id);
  return (
    <>
      <Link to="/orders" className="text-accent hover:underline">All orders</Link>
      <PageHeader title={data.orderNumber} description={`Placed ${formatDateTime(data.createdAt)} by ${data.customerEmail}`} actions={<>
        <span className="self-center" aria-live="polite"><StatusBadge status={data.status} /></span>
        {mayCancel && <Button variant="danger" onClick={() => { cancel.reset(); setConfirming(true); }}>Cancel order</Button>}</>} />
      {data.failureReason && <p role="status" className="mb-4 rounded-md bg-bad-wash px-3 py-2 text-bad">{data.failureReason}</p>}
      <div className="grid items-start gap-4 xl:grid-cols-[2fr_1fr]">
        <div className="grid gap-4">
          <Panel title="Items">
            <DataTable caption="Order items" rows={data.items} rowKey={(item) => item.productId} columns={[
              { header: "SKU", cell: (item) => <span className="font-medium whitespace-nowrap">{item.sku}</span> }, { header: "Product", cell: (item) => item.name },
              { header: "Price when ordered", numeric: true, cell: (item) => formatMoney(item.unitPrice, data.currency) },
              { header: "Quantity", numeric: true, cell: (item) => formatNumber(item.quantity) },
              { header: "Line total", numeric: true, cell: (item) => formatMoney(item.lineTotal, data.currency) }]} />
            <p className="flex justify-between border-t border-line px-4 py-3 font-semibold"><span>Order total</span><span>{formatMoney(data.totalAmount, data.currency)}</span></p>
          </Panel>
          <Panel title="Delivery and processing"><dl className="grid gap-4 p-4 sm:grid-cols-2">
            <Detail label="Ship to">{data.shippingAddress.recipient}<br />{data.shippingAddress.addressLine}<br />{data.shippingAddress.city}, {data.shippingAddress.region} {data.shippingAddress.postalCode}, {data.shippingAddress.country}</Detail>
            <Detail label="Warehouse">{data.warehouseCode ?? "Not assigned yet"}</Detail>
            <Detail label="Tracking reference">{data.trackingReference ?? "Not shipped yet"}</Detail>
            <Detail label="Payment (simulated)">{humanize(data.paymentStatus)}</Detail>
            <Detail label="Workflow step">{timeline.data ? humanize(timeline.data.sagaStep) : "…"}</Detail>
            <Detail label="Correlation ID"><span className="break-all">{data.correlationId}</span></Detail></dl></Panel>
        </div>
        <Panel title="Timeline">
          {timeline.isError ? <ErrorMessage error={timeline.error} /> : !timeline.data ? <Loading /> : (
            <ol className="p-4">{timeline.data.entries.map((entry, index) => (
              <li key={`${entry.occurredAt}-${index}`} className="relative border-l-2 border-line pb-5 pl-5 last:border-transparent last:pb-0">
                <span aria-hidden className="absolute top-1 -left-[7px] size-3 rounded-full border-2 border-surface bg-accent" />
                <div className="flex flex-wrap items-center gap-2"><span className="font-medium">{humanize(entry.eventType)}</span>{entry.fromStatus !== entry.toStatus && <StatusBadge status={entry.toStatus} />}</div>
                {entry.detail && <p>{entry.detail}</p>}
                <p className="text-xs text-muted">{formatDateTime(entry.occurredAt)}, {entry.actor}</p>
              </li>))}</ol>)}
        </Panel>
      </div>
      <ConfirmDialog open={confirming} title={`Cancel ${data.orderNumber}`} confirmLabel="Cancel order" busy={cancel.isPending} error={cancel.error} onClose={() => setConfirming(false)} onConfirm={() => cancel.mutate()}>
        <p className="mb-3">Warehouse work stops and reserved stock is released. If the parcel has already left, the order stays shipped.</p>
        <Field label="Reason" hint="Optional"><Input maxLength={300} value={reason} onChange={(event) => setReason(event.target.value)} /></Field>
      </ConfirmDialog>
    </>
  );
}

const Detail = ({ label, children }: { label: string; children: ReactNode }) => <div><dt className="text-xs text-muted">{label}</dt><dd className="mt-0.5">{children}</dd></div>;
