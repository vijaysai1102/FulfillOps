import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import { DataTable, PagedTable } from "../components/DataTable";
import { Button, Dialog, ErrorMessage, Field, Input, Loading, PageHeader, Panel, SearchBox, Select, StatusBadge } from "../components/ui";
import { api, query } from "../lib/api";
import { formatDateTime, formatNumber, humanize } from "../lib/format";
import { useSession } from "../lib/session";
import { type Page, type Shipment, type ShipmentDetail, SHIPMENT_STATUSES, type ShipmentStatus } from "../lib/types";
import { useFilters } from "../lib/useFilters";

const PAGE_SIZE = 15;
const REFRESH_MS = 5_000;
export const NEXT_STEP: Partial<Record<ShipmentStatus, { status: ShipmentStatus; label: string }>> = {
  PENDING: { status: "PICKING", label: "Start picking" }, PICKING: { status: "PACKED", label: "Mark as packed" },
  PACKED: { status: "SHIPPED", label: "Hand to carrier" }, SHIPPED: { status: "DELIVERED", label: "Confirm delivery" },
};
const CAN_FAIL: ShipmentStatus[] = ["PENDING", "PICKING", "PACKED"];

export default function FulfillmentPage() {
  const { get, set, page } = useFilters();
  const selected = get("shipment");
  const filters = { search: get("search"), status: get("status"), assignedToMe: get("assignedToMe"), page, size: PAGE_SIZE };
  const shipments = useQuery({ queryKey: ["shipments", filters], queryFn: () => api<Page<Shipment>>(`/shipments${query(filters)}`), placeholderData: keepPreviousData, refetchInterval: REFRESH_MS });
  return (
    <>
      <PageHeader title="Fulfillment" description="Pick, pack and ship confirmed orders" />
      <Panel>
        <div className="flex flex-wrap items-center gap-2 border-b border-line p-3">
          <SearchBox label="Search order or tracking" value={filters.search} onChange={(search) => set({ search })} />
          <Select aria-label="Shipment status" className="sm:w-44" value={filters.status} onChange={(event) => set({ status: event.target.value })}><option value="">All statuses</option>{SHIPMENT_STATUSES.map((status) => <option key={status} value={status}>{humanize(status)}</option>)}</Select>
          <label className="flex min-h-9 items-center gap-2"><input type="checkbox" checked={filters.assignedToMe === "true"} onChange={(event) => set({ assignedToMe: event.target.checked ? "true" : "" })} />Assigned to me</label>
        </div>
        <PagedTable caption="Fulfillment tasks" result={shipments} rowKey={(row) => row.id} onPageChange={(next) => set({ page: next })} empty="No tasks match these filters" columns={[
          { header: "Order", cell: (row) => <button type="button" className="font-medium whitespace-nowrap text-accent hover:underline" onClick={() => set({ shipment: row.id, page })}>{row.orderNumber}</button> },
          { header: "Warehouse", cell: (row) => row.warehouseCode },
          { header: "Units", numeric: true, cell: (row) => formatNumber(row.items.reduce((sum, item) => sum + item.quantity, 0)) },
          { header: "Status", cell: (row) => <StatusBadge status={row.status} /> },
          { header: "Assigned to", cell: (row) => row.assignedTo ?? <span className="text-muted">Unassigned</span> },
          { header: "Tracking", cell: (row) => row.trackingReference ?? <span className="text-muted">None</span> },
          { header: "Created", cell: (row) => <span className="whitespace-nowrap">{formatDateTime(row.createdAt)}</span> },
        ]} />
      </Panel>
      {selected && <ShipmentDialog shipmentId={selected} onClose={() => set({ shipment: "", page })} />}
    </>
  );
}

function ShipmentDialog({ shipmentId, onClose }: { shipmentId: string; onClose: () => void }) {
  const { can } = useSession();
  const queryClient = useQueryClient();
  const [failing, setFailing] = useState(false);
  const [reason, setReason] = useState("");
  const detail = useQuery({ queryKey: ["shipment", shipmentId], queryFn: () => api<ShipmentDetail>(`/shipments/${shipmentId}`) });
  const store = async (updated: ShipmentDetail) => { queryClient.setQueryData(["shipment", shipmentId], updated); setFailing(false); await queryClient.invalidateQueries({ queryKey: ["shipments"] }); };
  const move = useMutation({
    mutationFn: (body: { status: ShipmentStatus; note?: string }) => api<ShipmentDetail>(`/shipments/${shipmentId}/status`, { method: "PATCH", body }), onSuccess: store,
    // The order may have been cancelled meanwhile, so show the current state next to the error.
    onError: () => queryClient.invalidateQueries({ queryKey: ["shipment", shipmentId] }),
  });
  const assign = useMutation({ mutationFn: () => api<ShipmentDetail>(`/shipments/${shipmentId}/assign`, { method: "POST" }), onSuccess: store });
  const shipment = detail.data?.shipment;
  const next = shipment && NEXT_STEP[shipment.status];
  const error = move.error ?? assign.error;
  return (
    <Dialog open wide title={shipment ? `Shipment for ${shipment.orderNumber}` : "Shipment"} onClose={onClose}>
      {detail.isPending ? <Loading /> : detail.isError ? <ErrorMessage error={detail.error} onRetry={() => void detail.refetch()} /> : shipment && (
        <div className="grid gap-4">
          <div className="flex flex-wrap items-center gap-x-4 gap-y-1"><span aria-live="polite"><StatusBadge status={shipment.status} /></span><span>{shipment.warehouseCode}</span><span className="text-muted">{shipment.assignedTo ?? "Unassigned"}</span>
            {shipment.trackingReference && <span>Tracking {shipment.trackingReference}</span>}<Link className="text-accent hover:underline" to={`/orders/${shipment.orderId}`}>Open order</Link></div>
          {shipment.failureReason && <p className="rounded-md bg-bad-wash px-3 py-2 text-bad">{shipment.failureReason}</p>}
          <DataTable caption="Items to pick" rows={shipment.items} rowKey={(item) => item.sku} columns={[{ header: "SKU", cell: (item) => item.sku }, { header: "Product", cell: (item) => item.name }, { header: "Quantity", numeric: true, cell: (item) => item.quantity }]} />
          <p className="text-muted">Ship to {shipment.shippingAddress.recipient}, {shipment.shippingAddress.addressLine}, {shipment.shippingAddress.city}, {shipment.shippingAddress.region} {shipment.shippingAddress.postalCode}</p>
          {error && <ErrorMessage error={error} />}
          {can("fulfillment:write") && (failing ? (
            <form className="grid gap-3 rounded-md border border-line p-3" onSubmit={(event) => { event.preventDefault(); move.mutate({ status: "FAILED", note: reason }); }}>
              <Field label="What went wrong?" hint="The order fails and its stock is released"><Input required maxLength={300} value={reason} onChange={(event) => setReason(event.target.value)} /></Field>
              <div className="flex justify-end gap-2"><Button onClick={() => setFailing(false)}>Go back</Button><Button type="submit" variant="danger" busy={move.isPending}>Report failure</Button></div></form>
          ) : (
            <div className="flex flex-wrap justify-end gap-2">
              {shipment.status === "PENDING" && <Button busy={assign.isPending} onClick={() => assign.mutate()}>Assign to me</Button>}
              {CAN_FAIL.includes(shipment.status) && <Button onClick={() => setFailing(true)}>Report a problem</Button>}
              {next && <Button variant="primary" busy={move.isPending} onClick={() => move.mutate({ status: next.status })}>{next.label}</Button>}
            </div>))}
          <section><h3 className="mb-2 font-semibold">History</h3><ol className="grid gap-1.5">{detail.data.history.map((entry, index) => (
            <li key={index} className="flex flex-wrap gap-x-2"><span className="font-medium">{humanize(entry.toStatus)}</span><span className="text-muted">{formatDateTime(entry.occurredAt)}, {entry.actor}</span>{entry.note && <span>{entry.note}</span>}</li>))}</ol></section>
        </div>)}
    </Dialog>
  );
}
