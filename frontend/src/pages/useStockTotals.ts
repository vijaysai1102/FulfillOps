import { useQueries } from "@tanstack/react-query";
import { ApiError, api } from "../lib/api";

/** Available units per SKU across warehouses. A SKU without stock records maps to null. */
export function useStockTotals(skus: string[], enabled: boolean) {
  return useQueries({
    queries: skus.map((sku) => ({
      queryKey: ["inventory", "sku", sku],
      enabled,
      queryFn: async () => {
        try {
          return { sku, available: (await api<{ available: number }>(`/inventory/${encodeURIComponent(sku)}`)).available };
        } catch (error) {
          if (error instanceof ApiError && error.status === 404) return { sku, available: null };
          throw error;
        }
      },
    })),
    combine: (results) => new Map(results.flatMap((result) => (result.data ? [[result.data.sku, result.data.available] as const] : []))),
  });
}
