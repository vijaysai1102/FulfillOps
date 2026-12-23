import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Pencil, Plus, Trash2 } from "lucide-react";
import { type FormEvent, useState } from "react";
import { DataTable, PagedTable } from "../components/DataTable";
import { Badge, Button, ConfirmDialog, Dialog, ErrorMessage, Field, Input, Loading, PageHeader, Panel, SearchBox, Select, StatusBadge, Tabs } from "../components/ui";
import { ApiError, api, query } from "../lib/api";
import { formatMoney, formatNumber, humanize } from "../lib/format";
import { useSession } from "../lib/session";
import { type Category, type Page, type Product, PRODUCT_STATUSES, type ProductStatus } from "../lib/types";
import { useFilters } from "../lib/useFilters";
import { useStockTotals } from "./useStockTotals";

const PAGE_SIZE = 15;
const useCategories = () => useQuery({ queryKey: ["categories"], queryFn: () => api<Category[]>("/categories") });

export default function CatalogPage() {
  const { can } = useSession();
  const { get, set } = useFilters();
  const [editing, setEditing] = useState<Product | "new" | null>(null);
  const tab = get("tab") === "categories" ? "categories" : "products";
  return (
    <>
      <PageHeader title="Product catalog" description="Products, prices and categories" actions={
        can("product:write") && tab === "products" && <Button variant="primary" onClick={() => setEditing("new")}><Plus aria-hidden className="size-4" />Add product</Button>
      } />
      <Tabs active={tab} onChange={(id) => set({ tab: id })} tabs={[{ id: "products", label: "Products" }, { id: "categories", label: "Categories" }]} />
      {tab === "products" ? <ProductList onEdit={setEditing} /> : <CategoryList />}
      {editing && <ProductDialog product={editing === "new" ? null : editing} onClose={() => setEditing(null)} />}
    </>
  );
}

function ProductList({ onEdit }: { onEdit: (product: Product) => void }) {
  const { can } = useSession();
  const { get, set, page } = useFilters();
  const categories = useCategories();
  const filters = { search: get("search"), categoryId: get("categoryId"), status: get("status"), sort: get("sort") || "name,asc", page, size: PAGE_SIZE };
  const products = useQuery({ queryKey: ["products", filters], queryFn: () => api<Page<Product>>(`/products${query(filters)}`), placeholderData: keepPreviousData });
  const stockTotals = useStockTotals(products.data?.items.map((product) => product.sku) ?? [], can("inventory:read"));
  return (
    <Panel>
      <div className="flex flex-wrap gap-2 border-b border-line p-3">
        <SearchBox label="Search SKU or name" value={filters.search} onChange={(search) => set({ search })} />
        <Select aria-label="Category" className="sm:w-48" value={filters.categoryId} onChange={(event) => set({ categoryId: event.target.value })}>
          <option value="">All categories</option>{categories.data?.map((category) => <option key={category.id} value={category.id}>{category.name}</option>)}
        </Select>
        <Select aria-label="Status" className="sm:w-40" value={filters.status} onChange={(event) => set({ status: event.target.value })}>
          <option value="">All statuses</option>{PRODUCT_STATUSES.map((status) => <option key={status} value={status}>{humanize(status)}</option>)}
        </Select>
        <Select aria-label="Sort" className="sm:w-44" value={filters.sort} onChange={(event) => set({ sort: event.target.value })}>
          <option value="name,asc">Name A to Z</option><option value="price,asc">Lowest price</option><option value="price,desc">Highest price</option><option value="updatedAt,desc">Recently updated</option>
        </Select>
      </div>
      <PagedTable caption="Products" result={products} rowKey={(product) => product.id} onPageChange={(next) => set({ page: next })} empty="No products match these filters" columns={[
        { header: "SKU", cell: (product) => <span className="font-medium whitespace-nowrap">{product.sku}</span> },
        { header: "Name", cell: (product) => product.name },
        { header: "Category", cell: (product) => product.categoryName },
        { header: "Price", numeric: true, cell: (product) => formatMoney(product.price, product.currency) },
        { header: "Status", cell: (product) => <StatusBadge status={product.status} /> },
        ...(can("inventory:read") ? [{ header: "In stock", numeric: true, cell: (product: Product) => <StockCell quantity={stockTotals.get(product.sku)} /> }] : []),
        ...(can("product:write") ? [{ header: "Actions", cell: (product: Product) => <Button variant="ghost" aria-label={`Edit ${product.name}`} onClick={() => onEdit(product)}><Pencil aria-hidden className="size-4" />Edit</Button> }] : []),
      ]} />
    </Panel>
  );
}

function StockCell({ quantity }: { quantity: number | null | undefined }) {
  if (quantity === undefined) return "…";
  if (quantity === null) return <span className="text-muted">Not stocked</span>;
  return quantity === 0 ? <Badge tone="bad">Out of stock</Badge> : formatNumber(quantity);
}

function ProductDialog({ product, onClose }: { product: Product | null; onClose: () => void }) {
  const queryClient = useQueryClient();
  const categories = useCategories();
  const [form, setForm] = useState({
    sku: product?.sku ?? "", name: product?.name ?? "", description: product?.description ?? "", categoryId: product?.categoryId ?? "",
    price: product ? String(product.price) : "", status: product?.status ?? ("ACTIVE" as ProductStatus),
  });
  const save = useMutation({
    mutationFn: () => {
      const { sku, ...fields } = form;
      const body = { ...fields, price: Number(form.price) };
      return product ? api(`/products/${product.id}`, { method: "PUT", body: { ...body, version: product.version } }) : api("/products", { method: "POST", body: { ...body, sku } });
    },
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["products"] });
      onClose();
    },
  });
  const errors = save.error instanceof ApiError ? save.error.fieldErrors : {};
  const update = (name: keyof typeof form) => (event: { target: { value: string } }) => setForm({ ...form, [name]: event.target.value });
  return (
    <Dialog open title={product ? `Edit ${product.sku}` : "Add product"} onClose={onClose}>
      <form className="grid gap-3 sm:grid-cols-2" onSubmit={(event: FormEvent) => { event.preventDefault(); save.mutate(); }}>
        <Field label="SKU" error={errors.sku} hint={product ? "A SKU cannot be changed" : "Letters, digits and hyphens"}><Input required disabled={!!product} value={form.sku} onChange={update("sku")} /></Field>
        <Field label="Price (USD)" error={errors.price}><Input type="number" required min="0.01" step="0.01" value={form.price} onChange={update("price")} /></Field>
        <div className="sm:col-span-2"><Field label="Name" error={errors.name}><Input required maxLength={160} value={form.name} onChange={update("name")} /></Field></div>
        <div className="sm:col-span-2"><Field label="Description" error={errors.description}><Input maxLength={2000} value={form.description} onChange={update("description")} /></Field></div>
        <Field label="Category" error={errors.categoryId}><Select required value={form.categoryId} onChange={update("categoryId")}>
          <option value="">Choose a category</option>{categories.data?.map((category) => <option key={category.id} value={category.id}>{category.name}</option>)}</Select></Field>
        <Field label="Status"><Select value={form.status} onChange={update("status")}>{PRODUCT_STATUSES.map((status) => <option key={status} value={status}>{humanize(status)}</option>)}</Select></Field>
        <div className="sm:col-span-2">{save.isError && <ErrorMessage error={save.error} />}
          <div className="mt-2 flex justify-end gap-2"><Button onClick={onClose}>Cancel</Button><Button type="submit" variant="primary" busy={save.isPending}>Save product</Button></div></div>
      </form>
    </Dialog>
  );
}

function CategoryList() {
  const { can } = useSession();
  const queryClient = useQueryClient();
  const categories = useCategories();
  const [editing, setEditing] = useState<Category | "new" | null>(null);
  const [deleting, setDeleting] = useState<Category | null>(null);
  const remove = useMutation({
    mutationFn: (category: Category) => api(`/categories/${category.id}`, { method: "DELETE" }),
    onSuccess: async () => { await queryClient.invalidateQueries({ queryKey: ["categories"] }); setDeleting(null); },
  });
  if (categories.isPending) return <Loading />;
  if (categories.isError) return <ErrorMessage error={categories.error} onRetry={() => void categories.refetch()} />;
  return (
    <Panel title="Categories" actions={can("product:write") && <Button onClick={() => setEditing("new")}><Plus aria-hidden className="size-4" />Add category</Button>}>
      <DataTable caption="Categories" rows={categories.data} rowKey={(category) => category.id} columns={[
        { header: "Name", cell: (category) => <span className="font-medium">{category.name}</span> },
        { header: "Description", cell: (category) => category.description || <span className="text-muted">None</span> },
        ...(can("product:write") ? [{ header: "Actions", cell: (category: Category) => <>
          <Button variant="ghost" aria-label={`Edit ${category.name}`} onClick={() => setEditing(category)}><Pencil aria-hidden className="size-4" />Edit</Button>
          <Button variant="ghost" aria-label={`Delete ${category.name}`} onClick={() => { remove.reset(); setDeleting(category); }}><Trash2 aria-hidden className="size-4" />Delete</Button></> }] : []),
      ]} />
      {editing && <CategoryDialog category={editing === "new" ? null : editing} onClose={() => setEditing(null)} />}
      <ConfirmDialog open={!!deleting} title="Delete category" confirmLabel="Delete category" busy={remove.isPending} error={remove.error} onClose={() => setDeleting(null)} onConfirm={() => deleting && remove.mutate(deleting)}>
        <p>Delete <strong>{deleting?.name}</strong>? Only a category without products can be deleted.</p>
      </ConfirmDialog>
    </Panel>
  );
}

function CategoryDialog({ category, onClose }: { category: Category | null; onClose: () => void }) {
  const queryClient = useQueryClient();
  const [name, setName] = useState(category?.name ?? "");
  const [description, setDescription] = useState(category?.description ?? "");
  const save = useMutation({
    mutationFn: () => api(category ? `/categories/${category.id}` : "/categories", { method: category ? "PUT" : "POST", body: { name, description } }),
    onSuccess: async () => {
      await Promise.all([queryClient.invalidateQueries({ queryKey: ["categories"] }), queryClient.invalidateQueries({ queryKey: ["products"] })]);
      onClose();
    },
  });
  return (
    <Dialog open title={category ? "Edit category" : "Add category"} onClose={onClose}>
      <form className="grid gap-3" onSubmit={(event) => { event.preventDefault(); save.mutate(); }}>
        <Field label="Name"><Input required maxLength={80} value={name} onChange={(event) => setName(event.target.value)} /></Field>
        <Field label="Description"><Input maxLength={300} value={description} onChange={(event) => setDescription(event.target.value)} /></Field>
        {save.isError && <ErrorMessage error={save.error} />}
        <div className="flex justify-end gap-2"><Button onClick={onClose}>Cancel</Button><Button type="submit" variant="primary" busy={save.isPending}>Save category</Button></div>
      </form>
    </Dialog>
  );
}
