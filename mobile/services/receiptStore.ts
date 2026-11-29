import type { RecordResult } from './types';

// The receipt screen reads the payment that was just recorded from here,
// instead of squeezing the whole result into route params.
let last: RecordResult | null = null;

export function setLastReceipt(r: RecordResult) {
  last = r;
}

export function getLastReceipt(): RecordResult | null {
  return last;
}
