import { useCallback } from "react";
import { useSearchParams } from "react-router";

/** Keeps filters in the URL so that a filtered view survives reload and can be shared. */
export function useFilters() {
  const [parameters, setParameters] = useSearchParams();
  const get = useCallback((name: string) => parameters.get(name) ?? "", [parameters]);
  const set = useCallback(
    (changes: Record<string, string | number>) =>
      setParameters(
        (current) => {
          const next = new URLSearchParams(current);
          // Any filter change starts again at the first page unless the page itself changed.
          if (!("page" in changes)) next.delete("page");
          Object.entries(changes).forEach(([name, value]) => (value === "" ? next.delete(name) : next.set(name, String(value))));
          return next;
        },
        { replace: true },
      ),
    [setParameters],
  );
  return { get, set, page: Number(parameters.get("page") ?? 0) };
}
