const SECONDS_PER_MINUTE = 60;
const MINUTES_PER_HOUR = 60;

export const formatNumber = (value: number) => new Intl.NumberFormat("en-US").format(value);

export const formatMoney = (value: number, currency = "USD") =>
  new Intl.NumberFormat("en-US", { style: "currency", currency }).format(value);

export const formatDateTime = (value: string) =>
  new Intl.DateTimeFormat("en-US", { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit", second: "2-digit" })
    .format(new Date(value));

export function formatDuration(seconds?: number) {
  if (seconds === undefined || seconds === null) return "No data";
  if (seconds < 1) return `${Math.round(seconds * 1000)} ms`;
  if (seconds < SECONDS_PER_MINUTE) return `${seconds.toFixed(1)} s`;
  const minutes = seconds / SECONDS_PER_MINUTE;
  return minutes < MINUTES_PER_HOUR ? `${minutes.toFixed(1)} min` : `${(minutes / MINUTES_PER_HOUR).toFixed(1)} h`;
}

/** RESERVING_INVENTORY becomes "Reserving inventory"; OrderShipped becomes "Order shipped". */
export function humanize(identifier: string) {
  const words = identifier.replace(/([a-z])([A-Z])/g, "$1 $2").replaceAll("_", " ").toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

export const formatSigned = (value: number) => (value > 0 ? `+${formatNumber(value)}` : formatNumber(value));
