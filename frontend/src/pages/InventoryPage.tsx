import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { SlidersHorizontal } from "lucide-react";
import { type FormEvent, useState } from "react";
import { DataTable, PagedTable } from "../components/DataTable";
import { Badge, Button, ConfirmDialog, Dialog, ErrorMessage, Field, Input, Loading, PageHeader, Panel, SearchBox, Select, StatusBadge, Tabs } from "../components/ui";
import { ApiError, api, query } from "../lib/api";
import { formatDateTime, formatNumber, formatSigned, humanize } from "../lib/format";
import { useSession } from "../lib/session";
import { type Movement, MOVEMENT_TYPES, type Page, type Reservation, RESERVATION_STATUSES, type Stock, type Warehouse } from "../lib/types";
import { useFilters } from "../lib/useFilters";

const PAGE_SIZE = 15;
const TABS = [{ id: "stock", label: "Stock levels" }, { id: "reservations", label: "Reservations" }, { id: "movements", label: "Movement history" }, { id: "warehouses", label: "Warehouses" }] as const;
type TabId = (typeof TABS)[number]["id"];
const useWarehouses = () => useQuery({ queryKey: ["warehouses"], queryFn: () => api<Warehouse[]>("/warehouses") });

export default function InventoryPage() {
  const { can } = useSession();
  const { get, set } = useFilters();
  const [adjusting, setAdjusting] = useState<Stock | "new" | null>(null);
  const tab = (TABS.find((item) => item.id === get("tab"))?.id ?? "stock") as TabId;
  return (
    <>
      <PageHeader title="Inventory" description="Stock, reservations and movements in every warehouse" actions={can("inventory:write") && (
        <Button variant="primary" onClick={() => setAdjusting("new")}><SlidersHorizontal aria-hidden className="size-4" />Adjust stock</Button>)} />
      <Tabs active={tab} tabs={[...TABS]} onChange={(id) => set({ tab: id, search: "", status: "", type: "", warehouseId: "", lowStock: "" })} />
      {tab === "stock" && <StockTable onAdjust={setAdjusting} />}
      {tab === "reservations" && <ReservationTable />}
      {tab === "movements" && <MovementTable />}
      {tab === "warehouses" && <WarehouseTable />}
      {adjusting && <AdjustmentDialog stock={adjusting === "new" ? null : adjusting} onClose={() => setAdjusting(null)} />}
    </>
  );
}

function WarehouseFilter() {
  const { get, set } = useFilters();
  const warehouses = useWarehouses();
  return (
    <Select aria-label="Warehouse" className="sm:w-48" value={get("warehouseId")} onChange={(event) => set({ warehouseId: event.target.value })}>
      <option value="">All warehouses</option>{warehouses.data?.map((warehouse) => <option key={warehouse.id} value={warehouse.id}>{warehouse.code}</option>)}
    </Select>
  );
}

function StockTable({ onAdjust }: { onAdjust: (stock: Stock) => void }) {
  const { can } = useSession();
  const { get, set, page } = useFilters();
  const filters = { search: get("search"), warehouseId: get("warehouseId"), lowStock: get("lowStock"), page, size: PAGE_SIZE };
  const stock = useQuery({ queryKey: ["inventory", "stock", filters], queryFn: () => api<Page<Stock>>(`/inventory${query(filters)}`), placeholderData: keepPreviousData });
  return (
    <Panel>
      <div className="flex flex-wrap items-center gap-2 border-b border-line p-3">
        <SearchBox label="Search SKU" value={filters.search} onChange={(search) => set({ search })} /><WarehouseFilter />
        <label className="flex min-h-9 items-center gap-2"><input type="checkbox" checked={filters.lowStock === "true"} onChange={(event) => set({ lowStock: event.target.checked ? "true" : "" })} />Low stock only</label>
      </div>
      <PagedTable caption="Stock levels" result={stock} rowKey={(row) => row.id} onPageChange={(next) => set({ page: next })} empty="No stock matches these filters" columns={[
        { header: "SKU", cell: (row) => <span className="font-medium whitespace-nowrap">{row.sku}</span> },
        { header: "Warehouse", cell: (row) => row.warehouseCode },
        { header: "Available", numeric: true, cell: (row) => formatNumber(row.available) },
        { header: "Reserved", numeric: true, cell: (row) => formatNumber(row.reserved) },
        { header: "On hand", numeric: true, cell: (row) => formatNumber(row.onHand) },
        { header: "Reorder at", numeric: true, cell: (row) => formatNumber(row.reorderThreshold) },
        { header: "Level", cell: (row) => row.available === 0 ? <Badge tone="bad">Out of stock</Badge> : row.lowStock ? <Badge tone="warn">Low stock</Badge> : <Badge tone="good">Healthy</Badge> },
        ...(can("inventory:write") ? [{ header: "Actions", cell: (row: Stock) => <Button variant="ghost" aria-label={`Adjust ${row.sku} in ${row.warehouseCode}`} onClick={() => onAdjust(row)}>Adjust</Button> }] : []),
      ]} />
    </Panel>
  );
}

function ReservationTable() {
  const { can } = useSession();
  const queryClient = useQueryClient();
  const { get, set, page } = useFilters();
  const [releasing, setReleasing] = useState<Reservation | null>(null);
  const filters = { status: get("status"), page, size: PAGE_SIZE };
  const reservations = useQuery({ queryKey: ["inventory", "reservations", filters], queryFn: () => api<Page<Reservation>>(`/inventory/reservations${query(filters)}`), placeholderData: keepPreviousData });
  const release = useMutation({
    mutationFn: (reservation: Reservation) => api(`/inventory/reservations/${reservation.id}/release`, { method: "POST" }),
    onSuccess: async () => { await queryClient.invalidateQueries({ queryKey: ["inventory"] }); setReleasing(null); },
  });
  return (
    <Panel>
      <div className="border-b border-line p-3"><Select aria-label="Reservation status" className="sm:w-48" value={filters.status} onChange={(event) => set({ status: event.target.value })}>
        <option value="">All statuses</option>{RESERVATION_STATUSES.map((status) => <option key={status} value={status}>{humanize(status)}</option>)}</Select></div>
      <PagedTable caption="Reservations" result={reservations} rowKey={(row) => row.id} onPageChange={(next) => set({ page: next })} columns={[
        { header: "Created", cell: (row) => <span className="whitespace-nowrap">{formatDateTime(row.createdAt)}</span> },
        { header: "Source", cell: (row) => humanize(row.source) },
        { header: "Items", cell: (row) => row.lines.map((line) => `${line.sku} × ${line.quantity}`).join(", ") || <span className="text-muted">None</span> },
        { header: "Warehouse", cell: (row) => row.warehouseCode ?? <span className="text-muted">None</span> },
        { header: "Status", cell: (row) => <StatusBadge status={row.status} /> },
        { header: "Reason", cell: (row) => row.reason ?? "" },
        ...(can("inventory:write") ? [{ header: "Actions", cell: (row: Reservation) => row.source === "MANUAL" && row.status === "HELD" && <Button variant="ghost" onClick={() => { release.reset(); setReleasing(row); }}>Release</Button> }] : []),
      ]} />
      <ConfirmDialog open={!!releasing} title="Release reservation" confirmLabel="Release stock" busy={release.isPending} error={release.error} onClose={() => setReleasing(null)} onConfirm={() => releasing && release.mutate(releasing)}>
        <p>Return these items to available stock? This ends the reservation.</p>
      </ConfirmDialog>
    </Panel>
  );
}

function MovementTable() {
  const { get, set, page } = useFilters();
  const filters = { search: get("search"), warehouseId: get("warehouseId"), type: get("type"), page, size: PAGE_SIZE };
  const movements = useQuery({ queryKey: ["inventory", "movements", filters], queryFn: () => api<Page<Movement>>(`/inventory/movements${query(filters)}`), placeholderData: keepPreviousData });
  return (
    <Panel>
      <div className="flex flex-wrap gap-2 border-b border-line p-3">
        <SearchBox label="Search SKU" value={filters.search} onChange={(search) => set({ search })} /><WarehouseFilter />
        <Select aria-label="Movement type" className="sm:w-44" value={filters.type} onChange={(event) => set({ type: event.target.value })}><option value="">All types</option>{MOVEMENT_TYPES.map((type) => <option key={type} value={type}>{humanize(type)}</option>)}</Select>
      </div>
      <PagedTable caption="Stock movements" result={movements} rowKey={(row) => row.id} onPageChange={(next) => set({ page: next })} columns={[
        { header: "Time", cell: (row) => <span className="whitespace-nowrap">{formatDateTime(row.createdAt)}</span> },
        { header: "SKU", cell: (row) => <span className="font-medium whitespace-nowrap">{row.sku}</span> },
        { header: "Warehouse", cell: (row) => row.warehouseCode },
        { header: "Type", cell: (row) => humanize(row.type) },
        { header: "Available", numeric: true, cell: (row) => <>{formatSigned(row.availableDelta)} <span className="text-muted">→ {formatNumber(row.availableAfter)}</span></> },
        { header: "Reserved", numeric: true, cell: (row) => <>{formatSigned(row.reservedDelta)} <span className="text-muted">→ {formatNumber(row.reservedAfter)}</span></> },
        { header: "Reason", cell: (row) => row.reason },
        { header: "By", cell: (row) => row.actor },
      ]} />
    </Panel>
  );
}

function WarehouseTable() {
  const { can } = useSession();
  const warehouses = useWarehouses();
  const [editing, setEditing] = useState<Warehouse | "new" | null>(null);
  if (warehouses.isPending) return <Loading />;
  if (warehouses.isError) return <ErrorMessage error={warehouses.error} onRetry={() => void warehouses.refetch()} />;
  return (
    <Panel title="Warehouses" actions={can("inventory:write") && <Button onClick={() => setEditing("new")}>Add warehouse</Button>}>
      <DataTable caption="Warehouses" rows={warehouses.data} rowKey={(row) => row.id} columns={[
        { header: "Code", cell: (row) => <span className="font-medium">{row.code}</span> }, { header: "Name", cell: (row) => row.name },
        { header: "Location", cell: (row) => `${row.city}, ${row.region}` },
        { header: "Status", cell: (row) => <Badge tone={row.active ? "good" : "neutral"}>{row.active ? "Active" : "Inactive"}</Badge> },
        ...(can("inventory:write") ? [{ header: "Actions", cell: (row: Warehouse) => <Button variant="ghost" aria-label={`Edit ${row.name}`} onClick={() => setEditing(row)}>Edit</Button> }] : []),
      ]} />
      {editing && <WarehouseDialog warehouse={editing === "new" ? null : editing} onClose={() => setEditing(null)} />}
    </Panel>
  );
}

function WarehouseDialog({ warehouse, onClose }: { warehouse: Warehouse | null; onClose: () => void }) {
  const queryClient = useQueryClient();
  const [form, setForm] = useState({ code: warehouse?.code ?? "", name: warehouse?.name ?? "", city: warehouse?.city ?? "", region: warehouse?.region ?? "", active: warehouse?.active ?? true });
  const save = useMutation({
    mutationFn: () => {
      const { code, active, ...details } = form;
      return warehouse ? api(`/warehouses/${warehouse.id}`, { method: "PUT", body: { ...details, active } }) : api("/warehouses", { method: "POST", body: { ...details, code } });
    },
    onSuccess: async () => { await queryClient.invalidateQueries({ queryKey: ["warehouses"] }); onClose(); },
  });
  const update = (name: "code" | "name" | "city" | "region") => (event: { target: { value: string } }) => setForm({ ...form, [name]: event.target.value });
  return (
    <Dialog open title={warehouse ? `Edit ${warehouse.code}` : "Add warehouse"} onClose={onClose}>
      <form className="grid gap-3" onSubmit={(event) => { event.preventDefault(); save.mutate(); }}>
        <Field label="Code"><Input required disabled={!!warehouse} value={form.code} onChange={update("code")} /></Field>
        <Field label="Name"><Input required value={form.name} onChange={update("name")} /></Field>
        <Field label="City"><Input required value={form.city} onChange={update("city")} /></Field>
        <Field label="State or region"><Input required value={form.region} onChange={update("region")} /></Field>
        {warehouse && <label className="flex items-center gap-2"><input type="checkbox" checked={form.active} onChange={(event) => setForm({ ...form, active: event.target.checked })} />Active: new orders may use this warehouse</label>}
        {save.isError && <ErrorMessage error={save.error} />}
        <div className="flex justify-end gap-2"><Button onClick={onClose}>Cancel</Button><Button type="submit" variant="primary" busy={save.isPending}>Save warehouse</Button></div>
      </form>
    </Dialog>
  );
}

function AdjustmentDialog({ stock, onClose }: { stock: Stock | null; onClose: () => void }) {
  const queryClient = useQueryClient();
  const warehouses = useWarehouses();
  const [form, setForm] = useState({ sku: stock?.sku ?? "", warehouseId: stock?.warehouseId ?? "", quantityDelta: "", reason: "" });
  const [threshold, setThreshold] = useState(String(stock?.reorderThreshold ?? ""));
  const finish = async () => { await queryClient.invalidateQueries({ queryKey: ["inventory"] }); onClose(); };
  const adjust = useMutation({ mutationFn: () => api("/inventory/adjustments", { method: "POST", body: { ...form, quantityDelta: Number(form.quantityDelta) } }), onSuccess: finish });
  const changeThreshold = useMutation({ mutationFn: () => api(`/inventory/stock-levels/${stock?.id}`, { method: "PATCH", body: { reorderThreshold: Number(threshold) } }), onSuccess: finish });
  const errors = adjust.error instanceof ApiError ? adjust.error.fieldErrors : {};
  const update = (name: keyof typeof form) => (event: { target: { value: string } }) => setForm({ ...form, [name]: event.target.value });
  const resultingStock = stock && form.quantityDelta ? stock.available + Number(form.quantityDelta) : null;
  return (
    <Dialog open title={stock ? `Adjust ${stock.sku} in ${stock.warehouseCode}` : "Adjust stock"} onClose={onClose}>
      <form className="grid gap-3" onSubmit={(event: FormEvent) => { event.preventDefault(); adjust.mutate(); }}>
        {!stock && <>
          <Field label="SKU" error={errors.sku}><Input required value={form.sku} onChange={update("sku")} /></Field>
          <Field label="Warehouse"><Select required value={form.warehouseId} onChange={update("warehouseId")}><option value="">Choose a warehouse</option>{warehouses.data?.map((warehouse) => <option key={warehouse.id} value={warehouse.id}>{warehouse.code}</option>)}</Select></Field></>}
        <Field label="Change in quantity" error={errors.quantityDelta} hint={resultingStock === null ? "Use a negative number to remove stock" : `Available after this change: ${formatNumber(resultingStock)}`}>
          <Input type="number" step="1" required value={form.quantityDelta} onChange={update("quantityDelta")} /></Field>
        <Field label="Reason" error={errors.reason}><Input required maxLength={500} placeholder="Cycle count correction" value={form.reason} onChange={update("reason")} /></Field>
        {adjust.isError && <ErrorMessage error={adjust.error} />}
        <div className="flex justify-end gap-2"><Button onClick={onClose}>Cancel</Button><Button type="submit" variant="primary" busy={adjust.isPending}>Apply adjustment</Button></div>
      </form>
      {stock && <form className="mt-4 flex items-end gap-2 border-t border-line pt-4" onSubmit={(event) => { event.preventDefault(); changeThreshold.mutate(); }}>
        <div className="flex-1"><Field label="Reorder level"><Input type="number" min="0" required value={threshold} onChange={(event) => setThreshold(event.target.value)} /></Field></div>
        <Button type="submit" busy={changeThreshold.isPending}>Save level</Button></form>}
      {changeThreshold.isError && <ErrorMessage error={changeThreshold.error} />}
    </Dialog>
  );
}
