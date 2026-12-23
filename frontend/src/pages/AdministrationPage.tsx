import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import { DataTable, PagedTable } from "../components/DataTable";
import { Badge, Button, Dialog, ErrorMessage, Loading, PageHeader, Panel, SearchBox, Select, StatusBadge, Tabs } from "../components/ui";
import { api, query } from "../lib/api";
import { formatDateTime, formatSigned, humanize } from "../lib/format";
import { useSession } from "../lib/session";
import type { Movement, OrderActivity, Page, Role, ServiceHealth, ShipmentHistory, User } from "../lib/types";
import { useFilters } from "../lib/useFilters";

const PAGE_SIZE = 15;
const HEALTH_REFRESH_MS = 10_000;
const TABS = [{ id: "users", label: "Users and roles" }, { id: "health", label: "System health" }, { id: "activity", label: "Activity" }] as const;

export default function AdministrationPage() {
  const { get, set } = useFilters();
  const tab = TABS.find((item) => item.id === get("tab"))?.id ?? "users";
  return (
    <>
      <PageHeader title="Administration" description="Access, service health and operational history" />
      <Tabs active={tab} tabs={[...TABS]} onChange={(id) => set({ tab: id, search: "", feed: "" })} />
      {tab === "users" ? <Users /> : tab === "health" ? <SystemHealth /> : <Activity />}
    </>
  );
}

function Users() {
  const { user: currentUser } = useSession();
  const { get, set, page } = useFilters();
  const [editing, setEditing] = useState<User | null>(null);
  const filters = { search: get("search"), page, size: PAGE_SIZE };
  const users = useQuery({ queryKey: ["users", filters], queryFn: () => api<Page<User>>(`/users${query(filters)}`), placeholderData: keepPreviousData });
  return (
    <Panel>
      <div className="border-b border-line p-3"><SearchBox label="Search name or email" value={filters.search} onChange={(search) => set({ search })} /></div>
      <PagedTable caption="Users" result={users} rowKey={(user) => user.id} onPageChange={(next) => set({ page: next })} columns={[
        { header: "Name", cell: (user) => <span className="font-medium">{user.fullName}{user.id === currentUser?.id && <span className="font-normal text-muted"> (you)</span>}</span> },
        { header: "Email", cell: (user) => user.email }, { header: "Roles", cell: (user) => user.roles.map(humanize).join(", ") },
        { header: "Account", cell: (user) => <Badge tone={user.enabled ? "good" : "neutral"}>{user.enabled ? "Enabled" : "Disabled"}</Badge> },
        { header: "Actions", cell: (user) => <Button variant="ghost" aria-label={`Manage ${user.fullName}`} onClick={() => setEditing(user)}>Manage</Button> }]} />
      {editing && <UserDialog user={editing} onClose={() => setEditing(null)} />}
    </Panel>
  );
}

function UserDialog({ user, onClose }: { user: User; onClose: () => void }) {
  const queryClient = useQueryClient();
  const roles = useQuery({ queryKey: ["roles"], queryFn: () => api<Role[]>("/roles") });
  const [selected, setSelected] = useState(user.roles);
  const [enabled, setEnabled] = useState(user.enabled);
  const save = useMutation({
    mutationFn: async () => {
      await api(`/users/${user.id}/roles`, { method: "PUT", body: { roles: selected } });
      if (enabled !== user.enabled) await api(`/users/${user.id}/status`, { method: "PATCH", body: { enabled } });
    },
    onSuccess: onClose,
    onSettled: () => queryClient.invalidateQueries({ queryKey: ["users"] }),
  });
  return (
    <Dialog open title={`Manage ${user.fullName}`} onClose={onClose}>
      {roles.isPending ? <Loading /> : roles.isError ? <ErrorMessage error={roles.error} /> : (
        <form className="grid gap-4" onSubmit={(event) => { event.preventDefault(); save.mutate(); }}>
          <fieldset className="grid gap-2"><legend className="mb-1 font-medium">Roles</legend>{roles.data.map((role) => (
            <label key={role.name} className="flex items-start gap-2"><input type="checkbox" className="mt-1" checked={selected.includes(role.name)} onChange={(event) => setSelected(event.target.checked ? [...selected, role.name] : selected.filter((name) => name !== role.name))} />
              <span>{humanize(role.name)}<span className="block text-xs text-muted">{role.description}</span></span></label>))}</fieldset>
          <label className="flex items-center gap-2"><input type="checkbox" checked={enabled} onChange={(event) => setEnabled(event.target.checked)} />Account enabled</label>
          <p className="text-xs text-muted">Changes apply when the current access token expires, within 15 minutes.</p>
          {save.isError && <ErrorMessage error={save.error} />}
          <div className="flex justify-end gap-2"><Button onClick={onClose}>Cancel</Button><Button type="submit" variant="primary" disabled={selected.length === 0} busy={save.isPending}>Save changes</Button></div>
        </form>)}
    </Dialog>
  );
}

function SystemHealth() {
  const health = useQuery({ queryKey: ["system-health"], queryFn: () => api<ServiceHealth[]>("/system/health"), refetchInterval: HEALTH_REFRESH_MS });
  if (health.isPending) return <Loading />;
  if (health.isError) return <ErrorMessage error={health.error} onRetry={() => void health.refetch()} />;
  return <Panel title="Services"><DataTable caption="Service health" rows={health.data} rowKey={(row) => row.service} columns={[
    { header: "Service", cell: (row) => <span className="font-medium">{row.service}</span> }, { header: "Status", cell: (row) => <StatusBadge status={row.status} /> },
    { header: "Health check", numeric: true, cell: (row) => `${row.responseTimeMs} ms` }]} /></Panel>;
}

const FEEDS = ["orders", "inventory", "shipments"] as const;

function Activity() {
  const { get, set, page } = useFilters();
  const feed = FEEDS.find((item) => item === get("feed")) ?? "orders";
  const onPageChange = (next: number) => set({ page: next });
  return (
    <Panel title="Recent activity" actions={<Select aria-label="Activity source" className="!w-40" value={feed} onChange={(event) => set({ feed: event.target.value })}>{FEEDS.map((item) => <option key={item} value={item}>{humanize(item)}</option>)}</Select>}>
      {feed === "orders" && <OrderFeed page={page} onPageChange={onPageChange} />}
      {feed === "inventory" && <InventoryFeed page={page} onPageChange={onPageChange} />}
      {feed === "shipments" && <ShipmentFeed page={page} onPageChange={onPageChange} />}
    </Panel>
  );
}

interface FeedProps { page: number; onPageChange: (page: number) => void }
function useFeed<T>(path: string, page: number) {
  return useQuery({ queryKey: ["activity", path, page], queryFn: () => api<Page<T>>(`${path}${query({ page, size: PAGE_SIZE })}`), placeholderData: keepPreviousData });
}

function OrderFeed({ page, onPageChange }: FeedProps) {
  const feed = useFeed<OrderActivity>("/orders/activity", page);
  return <PagedTable caption="Order activity" result={feed} onPageChange={onPageChange} rowKey={(row) => `${row.orderId}-${row.eventType}-${row.occurredAt}`} columns={[
    { header: "Time", cell: (row) => formatDateTime(row.occurredAt) }, { header: "Event", cell: (row) => <Link className="text-accent hover:underline" to={`/orders/${row.orderId}`}>{humanize(row.eventType)}</Link> },
    { header: "Order status", cell: (row) => <StatusBadge status={row.toStatus} /> }, { header: "Detail", cell: (row) => row.detail ?? "" }, { header: "By", cell: (row) => row.actor }]} />;
}

function InventoryFeed({ page, onPageChange }: FeedProps) {
  const feed = useFeed<Movement>("/inventory/movements", page);
  return <PagedTable caption="Inventory activity" result={feed} onPageChange={onPageChange} rowKey={(row) => row.id} columns={[
    { header: "Time", cell: (row) => formatDateTime(row.createdAt) }, { header: "Event", cell: (row) => humanize(row.type) }, { header: "SKU", cell: (row) => row.sku },
    { header: "Available", numeric: true, cell: (row) => formatSigned(row.availableDelta) }, { header: "Detail", cell: (row) => row.reason }, { header: "By", cell: (row) => row.actor }]} />;
}

function ShipmentFeed({ page, onPageChange }: FeedProps) {
  const feed = useFeed<ShipmentHistory>("/shipments/activity", page);
  return <PagedTable caption="Shipment activity" result={feed} onPageChange={onPageChange} rowKey={(row) => `${row.shipmentId}-${row.occurredAt}`} columns={[
    { header: "Time", cell: (row) => formatDateTime(row.occurredAt) }, { header: "Shipment status", cell: (row) => <StatusBadge status={row.toStatus} /> },
    { header: "Detail", cell: (row) => row.note ?? "" }, { header: "By", cell: (row) => row.actor }]} />;
}
