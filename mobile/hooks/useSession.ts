import { useSyncExternalStore } from 'react';
import { getSession, subscribe } from '@/services/session';

export function useSession() {
  return useSyncExternalStore(subscribe, getSession, getSession);
}
