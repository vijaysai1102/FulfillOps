import { AlertCircle, Inbox, Loader2, RefreshCw, Search, X } from "lucide-react";
import {
  type ButtonHTMLAttributes, type InputHTMLAttributes, type ReactElement, type ReactNode, type SelectHTMLAttributes,
  cloneElement, useEffect, useId, useRef, useState,
} from "react";
import { ApiError } from "../lib/api";
import { humanize } from "../lib/format";

type Variant = "primary" | "secondary" | "danger" | "ghost";
const VARIANTS: Record<Variant, string> = {
  primary: "bg-accent text-accent-ink hover:opacity-90",
  secondary: "border border-line-strong bg-surface hover:bg-raised",
  danger: "bg-bad text-surface hover:opacity-90",
  ghost: "text-accent hover:bg-accent-wash",
};

export function Button({ variant = "secondary", busy, className = "", children, disabled, ...rest }:
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; busy?: boolean }) {
  return (
    <button
      type="button"
      {...rest}
      disabled={disabled || busy}
      className={`inline-flex min-h-9 items-center justify-center gap-1.5 rounded-md px-3 font-medium whitespace-nowrap transition disabled:cursor-not-allowed disabled:opacity-50 ${VARIANTS[variant]} ${className}`}
    >
      {busy && <Loader2 aria-hidden className="size-4 animate-spin" />}
      {children}
    </button>
  );
}

const CONTROL = "min-h-9 w-full rounded-md border border-line-strong bg-surface px-2.5 aria-invalid:border-bad";

export const Input = ({ className = "", ...rest }: InputHTMLAttributes<HTMLInputElement>) => (
  <input {...rest} className={`${CONTROL} ${className}`} />
);

export const Select = ({ className = "", ...rest }: SelectHTMLAttributes<HTMLSelectElement>) => (
  <select {...rest} className={`${CONTROL} ${className}`} />
);

/** Connects label, hint and error to the control for assistive technology. */
export function Field({ label, error, hint, children }:
  { label: string; error?: string; hint?: string; children: ReactElement<Record<string, unknown>> }) {
  const id = useId();
  const descriptionId = `${id}-description`;
  const description = error ?? hint;
  return (
    <div className="grid content-start gap-1">
      <label htmlFor={id} className="font-medium">{label}</label>
      {cloneElement(children, {
        id,
        "aria-invalid": error ? true : undefined,
        "aria-describedby": description ? descriptionId : undefined,
      })}
      {description && <p id={descriptionId} className={`text-xs ${error ? "text-bad" : "text-muted"}`}>{description}</p>}
    </div>
  );
}

const TONES = {
  neutral: "bg-raised text-muted",
  info: "bg-accent-wash text-accent",
  good: "bg-good-wash text-good",
  warn: "bg-warn-wash text-warn",
  bad: "bg-bad-wash text-bad",
};
type Tone = keyof typeof TONES;

const STATUS_TONES: Record<string, Tone> = {
  PENDING: "neutral", RESERVING_INVENTORY: "info", CONFIRMED: "info", PROCESSING: "info", SHIPPED: "info",
  DELIVERED: "good", CANCELLATION_PENDING: "warn", CANCELLED: "neutral", FAILED: "bad",
  PICKING: "info", PACKED: "info", ACTIVE: "good", INACTIVE: "neutral", DISCONTINUED: "bad",
  HELD: "warn", COMMITTED: "info", CONSUMED: "good", RELEASED: "neutral", EXPIRED: "bad", REJECTED: "bad",
  UP: "good", DOWN: "bad",
};

export const Badge = ({ tone = "neutral", children }: { tone?: Tone; children: ReactNode }) => (
  <span className={`inline-flex items-center rounded px-1.5 py-0.5 text-xs font-medium whitespace-nowrap ${TONES[tone]}`}>
    {children}
  </span>
);

export const StatusBadge = ({ status }: { status: string }) => (
  <Badge tone={STATUS_TONES[status] ?? "neutral"}>{humanize(status)}</Badge>
);

export const Panel = ({ title, actions, children, className = "" }:
  { title?: string; actions?: ReactNode; children: ReactNode; className?: string }) => (
  <section className={`min-w-0 rounded-lg border border-line bg-surface ${className}`}>
    {title && (
      <header className="flex min-h-12 flex-wrap items-center justify-between gap-2 border-b border-line px-4 py-2">
        <h2 className="font-semibold">{title}</h2>
        {actions}
      </header>
    )}
    {children}
  </section>
);

export const PageHeader = ({ title, description, actions }:
  { title: string; description?: string; actions?: ReactNode }) => (
  <div className="mb-4 flex flex-wrap items-start justify-between gap-3">
    <div>
      <h1 className="text-xl font-semibold text-balance">{title}</h1>
      {description && <p className="mt-0.5 text-muted">{description}</p>}
    </div>
    {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
  </div>
);

export const Loading = ({ label = "Loading" }: { label?: string }) => (
  <div role="status" className="flex items-center justify-center gap-2 p-8 text-muted">
    <Loader2 aria-hidden className="size-4 animate-spin" />{label}
  </div>
);

export const Empty = ({ children }: { children: ReactNode }) => (
  <div className="flex flex-col items-center gap-2 p-8 text-center text-muted">
    <Inbox aria-hidden className="size-6" />{children}
  </div>
);

export function ErrorMessage({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const message = error instanceof Error ? error.message : "Something went wrong";
  const correlationId = error instanceof ApiError ? error.correlationId : undefined;
  return (
    <div role="alert" className="m-3 flex flex-wrap items-center gap-2 rounded-md bg-bad-wash px-3 py-2 text-bad">
      <AlertCircle aria-hidden className="size-4 shrink-0" />
      <span className="min-w-0 flex-1">
        {message}
        {correlationId && <span className="block text-xs break-all opacity-80">Reference: {correlationId}</span>}
      </span>
      {onRetry && <Button onClick={onRetry}><RefreshCw aria-hidden className="size-4" />Try again</Button>}
    </div>
  );
}

const SEARCH_DELAY_MS = 300;

export function SearchBox({ value, onChange, label }: { value: string; onChange: (value: string) => void; label: string }) {
  const [text, setText] = useState(value);
  const latestOnChange = useRef(onChange);
  useEffect(() => {
    latestOnChange.current = onChange;
  });
  useEffect(() => {
    if (text === value) return;
    const timer = setTimeout(() => latestOnChange.current(text), SEARCH_DELAY_MS);
    return () => clearTimeout(timer);
  }, [text, value]);
  return (
    <div className="relative w-full sm:w-64">
      <Search aria-hidden className="absolute top-2.5 left-2.5 size-4 text-muted" />
      <Input type="search" aria-label={label} placeholder={label} className="pl-8" value={text}
        onChange={(event) => setText(event.target.value)} />
    </div>
  );
}

export function Dialog({ title, open, onClose, children, wide }:
  { title: string; open: boolean; onClose: () => void; children: ReactNode; wide?: boolean }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  useEffect(() => {
    const element = dialog.current;
    if (open && element && !element.open) element.showModal();
    return () => element?.close();
  }, [open]);
  if (!open) return null;
  return (
    <dialog ref={dialog} aria-labelledby={titleId} onCancel={(event) => { event.preventDefault(); onClose(); }}
      className={`m-auto max-h-[90dvh] w-[calc(100%-2rem)] overflow-auto rounded-lg border border-line bg-surface text-ink ${wide ? "max-w-3xl" : "max-w-lg"}`}>
      <header className="sticky top-0 z-10 flex items-center justify-between border-b border-line bg-surface px-4 py-2">
        <h2 id={titleId} className="font-semibold">{title}</h2>
        <button type="button" aria-label="Close" onClick={onClose} className="rounded p-2 hover:bg-raised"><X aria-hidden className="size-4" /></button>
      </header>
      <div className="p-4">{children}</div>
    </dialog>
  );
}

export function ConfirmDialog({ title, open, confirmLabel, busy, error, onConfirm, onClose, children }: {
  title: string; open: boolean; confirmLabel: string; busy?: boolean; error?: unknown;
  onConfirm: () => void; onClose: () => void; children: ReactNode;
}) {
  return (
    <Dialog title={title} open={open} onClose={onClose}>
      {children}
      {error ? <ErrorMessage error={error} /> : null}
      <div className="mt-4 flex justify-end gap-2">
        <Button onClick={onClose}>Go back</Button>
        <Button variant="danger" busy={busy} onClick={onConfirm}>{confirmLabel}</Button>
      </div>
    </Dialog>
  );
}

export function Tabs<T extends string>({ tabs, active, onChange }:
  { tabs: { id: T; label: string }[]; active: T; onChange: (id: T) => void }) {
  return (
    <nav aria-label="Sections" className="mb-4 flex gap-1 overflow-x-auto border-b border-line">
      {tabs.map((tab) => (
        <button key={tab.id} type="button" aria-current={tab.id === active ? "page" : undefined} onClick={() => onChange(tab.id)}
          className={`-mb-px border-b-2 px-3 py-2 font-medium whitespace-nowrap ${tab.id === active ? "border-accent text-accent" : "border-transparent text-muted hover:text-ink"}`}>
          {tab.label}
        </button>
      ))}
    </nav>
  );
}
