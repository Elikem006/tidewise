import AsyncStorage from '@react-native-async-storage/async-storage';
import type { CollectorView } from './types';

// The logged-in collector. Kept in memory for the API client and saved to the
// phone so she stays logged in between market days (the token lasts 3 days).

const KEY = 'tidewise.session.v1';

export interface Session {
  token: string;
  collector: CollectorView;
}

let current: Session | null = null;
/** Set when the server sent us back to log in, so the login screen can say why. */
let expiredNotice = false;
const listeners = new Set<() => void>();

function emit() {
  listeners.forEach((l) => {
    try {
      l();
    } catch {
      // one broken listener must not break the others
    }
  });
}

export function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function getSession(): Session | null {
  return current;
}

export function getToken(): string | null {
  return current?.token ?? null;
}

export async function loadSession(): Promise<Session | null> {
  try {
    const raw = await AsyncStorage.getItem(KEY);
    current = raw ? (JSON.parse(raw) as Session) : null;
  } catch {
    current = null;
  }
  emit();
  return current;
}

export async function saveSession(s: Session): Promise<void> {
  current = s;
  expiredNotice = false;
  emit();
  try {
    await AsyncStorage.setItem(KEY, JSON.stringify(s));
  } catch {
    // still logged in for this run of the app
  }
}

export async function clearSession(reason?: 'expired'): Promise<void> {
  if (!current && !reason) return;
  current = null;
  expiredNotice = reason === 'expired';
  emit();
  try {
    await AsyncStorage.removeItem(KEY);
  } catch {
    // nothing else to do
  }
}

/** Read once by the login screen. */
export function takeExpiredNotice(): boolean {
  const v = expiredNotice;
  expiredNotice = false;
  return v;
}
