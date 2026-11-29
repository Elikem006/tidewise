/** "GHS 1,234.50" — always two decimals. */
export function ghs(v: number | string | null | undefined): string {
  const n = typeof v === 'string' ? Number(v) : v ?? 0;
  const safe = Number.isFinite(n) ? (n as number) : 0;
  return 'GHS ' + safe.toLocaleString('en-GH', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

/** Just the number part, for the big amount field: "20.00". */
export function amount2(v: number): string {
  return (Number.isFinite(v) ? v : 0).toFixed(2);
}

/** Parses what the collector typed ("20", "20.5", "1,000") to a number, or NaN. */
export function parseAmount(s: string): number {
  const cleaned = s.replace(/[^0-9.]/g, '');
  if (!cleaned || (cleaned.match(/\./g) ?? []).length > 1) return NaN;
  return Math.round(Number(cleaned) * 100) / 100;
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const DAYS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];

/** "2026-11-28" -> "Sat 28 Nov" (date-only strings are read as local dates, no timezone shift). */
export function shortDate(iso: string): string {
  const [y, m, d] = iso.slice(0, 10).split('-').map(Number);
  const dt = new Date(y, m - 1, d);
  return `${DAYS[dt.getDay()]} ${d} ${MONTHS[m - 1]}`;
}

export function todayLong(): string {
  const dt = new Date();
  return `${DAYS[dt.getDay()]} ${dt.getDate()} ${MONTHS[dt.getMonth()]}`;
}

export function timeOf(isoInstant: string): string {
  const dt = new Date(isoInstant);
  return `${String(dt.getHours()).padStart(2, '0')}:${String(dt.getMinutes()).padStart(2, '0')}`;
}

export function firstName(name: string): string {
  return name.trim().split(/\s+/)[0] ?? name;
}
