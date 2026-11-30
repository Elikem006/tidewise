import axios, { AxiosError } from 'axios';
import { clearSession, getToken } from './session';
import type {
  AuthResponse,
  DaySummary,
  DisputeView,
  Method,
  PayoutView,
  RecordResult,
  ContributionView,
  TraderDetail,
  TraderSummary,
} from './types';

// EXPO_PUBLIC_API_URL comes from .env.local and is inlined when Metro bundles,
// so after changing it restart with `npx expo start --clear`.
export const API_URL = (process.env.EXPO_PUBLIC_API_URL ?? '').replace(/\/+$/, '');

const http = axios.create({
  baseURL: API_URL ? `${API_URL}/api` : undefined,
  timeout: 15000,
  headers: { 'Content-Type': 'application/json' },
});

http.interceptors.request.use((config) => {
  const token = getToken();
  if (token) config.headers.set('Authorization', `Bearer ${token}`);
  return config;
});

/** One error type for every screen: a plain message that is safe to show, plus what kind of problem it was. */
export class ApiError extends Error {
  constructor(
    message: string,
    public kind: 'network' | 'auth' | 'conflict' | 'invalid' | 'notfound' | 'server' | 'config',
    public status?: number,
    public code?: string,
  ) {
    super(message);
  }
}

function toApiError(e: unknown, isLogin: boolean): ApiError {
  if (e instanceof ApiError) return e;
  const err = e as AxiosError<{ code?: string; error?: string }>;
  if (!err.response) {
    if (err.code === 'ECONNABORTED') {
      return new ApiError('The server is taking too long. Check your internet and try again.', 'network');
    }
    return new ApiError('No connection to TideWise. Check your data or Wi-Fi and try again.', 'network');
  }
  const status = err.response.status;
  const body = err.response.data ?? {};
  const msg = typeof body.error === 'string' && body.error ? body.error : undefined;
  if (status === 401) {
    if (!isLogin) void clearSession('expired');
    return new ApiError(msg ?? 'Please log in again.', 'auth', status, body.code);
  }
  if (status === 409) return new ApiError(msg ?? 'This was already done.', 'conflict', status, body.code);
  if (status === 404) return new ApiError(msg ?? 'Not found.', 'notfound', status, body.code);
  if (status === 400 || status === 429) return new ApiError(msg ?? 'Please check and try again.', 'invalid', status, body.code);
  return new ApiError('Something went wrong on the TideWise server. Please try again.', 'server', status, body.code);
}

async function call<T>(fn: () => Promise<{ data: T }>, isLogin = false): Promise<T> {
  if (!API_URL) {
    throw new ApiError('The app has no server address. Set EXPO_PUBLIC_API_URL in mobile/.env.local.', 'config');
  }
  try {
    const res = await fn();
    return res.data;
  } catch (e) {
    throw toApiError(e, isLogin);
  }
}

export const api = {
  login: (phone: string, password: string) =>
    call(() => http.post<AuthResponse>('/auth/login', { phone, password }), true),

  daySummary: () => call(() => http.get<DaySummary>('/day-summary')),
  traders: () => call(() => http.get<TraderSummary[]>('/traders')),
  trader: (id: number) => call(() => http.get<TraderDetail>(`/traders/${id}`)),

  addTrader: (body: { name: string; phone: string; goods?: string; dailyAmount: number }) =>
    call(() => http.post<TraderDetail>('/traders', body)),

  record: (body: { traderId: number; amount: number; method: Method; confirmExtra?: boolean }) =>
    call(() => http.post<RecordResult>('/contributions', body)),

  contribution: (id: number) => call(() => http.get<ContributionView>(`/contributions/${id}`)),
  /** Today's payments recorded by this collector. */
  todaysContributions: () => call(() => http.get<ContributionView[]>('/contributions')),
  receipt: (id: number) => call(() => http.get<RecordResult>(`/contributions/${id}/receipt`)),

  payout: (traderId: number, method: Method) =>
    call(() => http.post<PayoutView>(`/traders/${traderId}/payout`, { method })),

  disputes: (traderId: number) => call(() => http.get<DisputeView[]>('/disputes', { params: { traderId } })),
  resolveDispute: (id: number, note: string) =>
    call(() => http.post<DisputeView>(`/disputes/${id}/resolve`, { note })),
};
