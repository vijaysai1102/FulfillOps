import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Plus } from "lucide-react";
import { Link } from "react-router";
import { PagedTable } from "../components/DataTable";
import { PageHeader, Panel, SearchBox, Select, StatusBadge } from "../components/ui";
import { api, query } from "../lib/api";
import { formatDateTime, formatMoney, formatNumber, humanize } from "../lib/format";
import { useSession } from "../lib/session";
import { ORDER_STATUSES, type OrderSummary, type Page } from "../lib/types";
import { useFilters } from "../lib/useFilters";

const PAGE_SIZE = 15;
const REFRESH_MS = 5_000;

export default function OrdersPage() {
  const { can } = useSession();
  const { get, set, page } = useFilters();
  const filters = { search: get("search"), status: get("status"), sort: get("sort") || "createdAt,desc", page, size: PAGE_SIZE };
  const orders = useQuery({ queryKey: ["orders", filters], queryFn: () => api<Page<OrderSummary>>(`/orders${query(filters)}`), placeholderData: keepPreviousData, refetchInterval: REFRESH_MS });
  return (
    <>
      <PageHeader title="Orders" description={can("order:read-all") ? "All customer orders" : "Your orders"} actions={can("order:create") && (
        <Link to="/orders/new" className="inline-flex min-h-9 items-center gap-1.5 rounded-md bg-accent px-3 font-medium text-accent-ink hover:opacity-90"><Plus aria-hidden className="size-4" />Create order</Link>)} />
      <Panel>
        <div className="flex flex-wrap gap-2 border-b border-line p-3">
          <SearchBox label="Search number or email" value={filters.search} onChange={(search) => set({ search })} />
          <Select aria-label="Order status" className="sm:w-52" value={filters.status} onChange={(event) => set({ status: event.target.value })}><option value="">All statuses</option>{ORDER_STATUSES.map((status) => <option key={status} value={status}>{humanize(status)}</option>)}</Select>
          <Select aria-label="Sort" className="sm:w-44" value={filters.sort} onChange={(event) => set({ sort: event.target.value })}><option value="createdAt,desc">Newest first</option><option value="createdAt,asc">Oldest first</option><option value="totalAmount,desc">Highest value</option></Select>
        </div>
        <PagedTable caption="Orders" result={orders} rowKey={(order) => order.id} onPageChange={(next) => set({ page: next })} empty="No orders match these filters" columns={[
          { header: "Order", cell: (order) => <Link to={`/orders/${order.id}`} className="font-medium whitespace-nowrap text-accent hover:underline">{order.orderNumber}</Link> },
          { header: "Customer", cell: (order) => order.customerEmail },
          { header: "Status", cell: (order) => <StatusBadge status={order.status} /> },
          { header: "Units", numeric: true, cell: (order) => formatNumber(order.itemCount) },
          { header: "Total", numeric: true, cell: (order) => formatMoney(order.totalAmount, order.currency) },
          { header: "Placed", cell: (order) => <span className="whitespace-nowrap">{formatDateTime(order.createdAt)}</span> },
        ]} />
      </Panel>
    </>
  );
}
