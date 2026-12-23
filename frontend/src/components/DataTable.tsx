import type { UseQueryResult } from "@tanstack/react-query";
import { ChevronLeft, ChevronRight } from "lucide-react";
import type { ReactNode } from "react";
import { formatNumber } from "../lib/format";
import type { Page } from "../lib/types";
import { Button, Empty, ErrorMessage, Loading } from "./ui";

export interface Column<T> {
  header: string;
  cell: (row: T) => ReactNode;
  numeric?: boolean;
}

export function DataTable<T>({ caption, columns, rows, rowKey, empty = "Nothing to show" }: {
  caption: string; columns: Column<T>[]; rows: T[]; rowKey: (row: T) => string | number; empty?: ReactNode;
}) {
  if (rows.length === 0) return <Empty>{empty}</Empty>;
  return (
    <div className="overflow-x-auto" tabIndex={0} role="region" aria-label={caption}>
      <table className="w-full border-collapse text-left">
        <caption className="sr-only">{caption}</caption>
        <thead>
          <tr className="border-b border-line text-xs text-muted">
            {columns.map((column) => (
              <th key={column.header} scope="col" className={`px-4 py-2 font-medium whitespace-nowrap ${column.numeric ? "text-right" : ""}`}>{column.header}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={rowKey(row)} className="border-b border-line last:border-0 hover:bg-raised/60">
              {columns.map((column) => (
                <td key={column.header} className={`px-4 py-2 align-middle ${column.numeric ? "text-right tabular-nums" : ""}`}>{column.cell(row)}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** Table with loading, error, empty and paging states for one paged endpoint. */
export function PagedTable<T>({ result, onPageChange, ...table }: {
  result: UseQueryResult<Page<T>>; onPageChange: (page: number) => void; caption: string; columns: Column<T>[];
  rowKey: (row: T) => string | number; empty?: ReactNode;
}) {
  if (result.isPending) return <Loading />;
  if (result.isError) return <ErrorMessage error={result.error} onRetry={() => void result.refetch()} />;
  const { items, page, size, totalItems, totalPages } = result.data;
  return (
    <div className={result.isPlaceholderData ? "opacity-60" : ""}>
      <DataTable {...table} rows={items} />
      {totalItems > 0 && (
        <div className="flex items-center justify-between gap-3 border-t border-line px-4 py-2 text-muted">
          <span aria-live="polite">
            {formatNumber(page * size + 1)}–{formatNumber(page * size + items.length)} of {formatNumber(totalItems)}
          </span>
          <div className="flex gap-1">
            <Button aria-label="Previous page" disabled={page === 0} onClick={() => onPageChange(page - 1)}><ChevronLeft aria-hidden className="size-4" /></Button>
            <Button aria-label="Next page" disabled={page + 1 >= totalPages} onClick={() => onPageChange(page + 1)}><ChevronRight aria-hidden className="size-4" /></Button>
          </div>
        </div>
      )}
    </div>
  );
}
