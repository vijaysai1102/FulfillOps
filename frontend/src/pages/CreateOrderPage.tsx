import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Plus, Trash2 } from "lucide-react";
import { type FormEvent, useRef, useState } from "react";
import { useNavigate } from "react-router";
import { Button, Empty, ErrorMessage, Field, Input, Loading, PageHeader, Panel, SearchBox } from "../components/ui";
import { ApiError, api, query } from "../lib/api";
import { formatMoney } from "../lib/format";
import { useSession } from "../lib/session";
import type { Order, Page, Product } from "../lib/types";

const PICKER_SIZE = 8;
const ADDRESS_FIELDS = [
  { name: "recipient", label: "Recipient", autoComplete: "name" }, { name: "addressLine", label: "Street address", autoComplete: "street-address" },
  { name: "city", label: "City", autoComplete: "address-level2" }, { name: "region", label: "State or region", autoComplete: "address-level1" },
  { name: "postalCode", label: "Postal code", autoComplete: "postal-code" }, { name: "country", label: "Country code", autoComplete: "country" },
] as const;
interface Line { product: Product; quantity: number }

export default function CreateOrderPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { user } = useSession();
  const [search, setSearch] = useState("");
  const [lines, setLines] = useState<Line[]>([]);
  const [address, setAddress] = useState({ recipient: user?.fullName ?? "", addressLine: "", city: "", region: "", postalCode: "", country: "US" });
  const lastAttempt = useRef({ body: "", key: "" });
  const products = useQuery({ queryKey: ["products", "picker", search], queryFn: () => api<Page<Product>>(`/products${query({ search, status: "ACTIVE", size: PICKER_SIZE })}`), placeholderData: keepPreviousData });
  const submit = useMutation({
    mutationFn: () => {
      const body = { items: lines.map((line) => ({ productId: line.product.id, quantity: line.quantity })), shippingAddress: address };
      const serialized = JSON.stringify(body);
      // Trying the same order again reuses the key, so a lost response cannot create a second order.
      if (lastAttempt.current.body !== serialized) lastAttempt.current = { body: serialized, key: crypto.randomUUID() };
      return api<Order>("/orders", { method: "POST", body, headers: { "Idempotency-Key": lastAttempt.current.key } });
    },
    onSuccess: async (order) => { await queryClient.invalidateQueries({ queryKey: ["orders"] }); await navigate(`/orders/${order.id}`); },
  });
  const errors = submit.error instanceof ApiError ? submit.error.fieldErrors : {};
  const total = lines.reduce((sum, line) => sum + line.product.price * line.quantity, 0);
  const add = (product: Product) => setLines((current) => current.some((line) => line.product.id === product.id)
    ? current.map((line) => line.product.id === product.id ? { ...line, quantity: line.quantity + 1 } : line) : [...current, { product, quantity: 1 }]);
  const setQuantity = (productId: string, quantity: number) => setLines((current) => current.map((line) => line.product.id === productId ? { ...line, quantity } : line));

  return (
    <>
      <PageHeader title="Create order" description="Stock is reserved after you place the order" />
      <form className="grid items-start gap-4 xl:grid-cols-2" onSubmit={(event: FormEvent) => { event.preventDefault(); submit.mutate(); }}>
        <Panel title="Add products" actions={<SearchBox label="Search products" value={search} onChange={setSearch} />}>
          {products.isPending ? <Loading /> : products.isError ? <ErrorMessage error={products.error} onRetry={() => void products.refetch()} /> : products.data.items.length === 0 ? <Empty>No active products match</Empty> : (
            <ul className="divide-y divide-line">{products.data.items.map((product) => (
              <li key={product.id} className="flex items-center gap-3 px-4 py-2"><span className="min-w-0 flex-1"><span className="block truncate font-medium">{product.name}</span><span className="text-xs text-muted">{product.sku}</span></span>
                <span className="tabular-nums">{formatMoney(product.price)}</span><Button aria-label={`Add ${product.name}`} onClick={() => add(product)}><Plus aria-hidden className="size-4" />Add</Button></li>))}</ul>)}
        </Panel>
        <div className="grid gap-4">
          <Panel title="Order items">
            {lines.length === 0 ? <Empty>Add at least one product</Empty> : <ul className="divide-y divide-line">{lines.map(({ product, quantity }) => (
              <li key={product.id} className="flex items-center gap-3 px-4 py-2"><span className="min-w-0 flex-1 truncate font-medium">{product.name}</span>
                <Input type="number" className="!w-20" min={1} max={10000} required aria-label={`Quantity of ${product.name}`} value={quantity || ""} onChange={(event) => setQuantity(product.id, Number(event.target.value))} />
                <span className="w-24 text-right tabular-nums">{formatMoney(product.price * quantity)}</span>
                <Button variant="ghost" aria-label={`Remove ${product.name}`} onClick={() => setLines(lines.filter((line) => line.product.id !== product.id))}><Trash2 aria-hidden className="size-4" /></Button></li>))}</ul>}
            <p className="flex justify-between border-t border-line px-4 py-3 font-semibold"><span>Estimated total</span><span>{formatMoney(total)}</span></p>
          </Panel>
          <Panel title="Shipping address"><div className="grid gap-3 p-4 sm:grid-cols-2">{ADDRESS_FIELDS.map((field) => (
            <Field key={field.name} label={field.label} error={errors[`shippingAddress.${field.name}`]}><Input required autoComplete={field.autoComplete} maxLength={field.name === "country" ? 2 : 200} value={address[field.name]}
              onChange={(event) => setAddress({ ...address, [field.name]: field.name === "country" ? event.target.value.toUpperCase() : event.target.value })} /></Field>))}</div>
            {submit.isError && <ErrorMessage error={submit.error} />}
            <div className="flex justify-end border-t border-line p-4"><Button type="submit" variant="primary" disabled={lines.length === 0} busy={submit.isPending}>Place order</Button></div></Panel>
        </div>
      </form>
    </>
  );
}
