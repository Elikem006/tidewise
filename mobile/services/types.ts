// Mirrors backend/src/main/java/com/tidewise/service/Views.java. Amounts arrive as JSON numbers.

export type Method = 'CASH' | 'MOMO';
export type TxStatus = 'PENDING' | 'COMPLETED' | 'FAILED';
export type TodayStatus = 'PAID' | 'PENDING' | 'NOT_PAID';

export interface CollectorView {
  id: number;
  name: string;
  phone: string;
  market: string | null;
  feePolicy: string;
  feePercent: number | null;
  cycleLengthDays: number;
  traderCount: number;
}

export interface AuthResponse {
  token: string;
  expiresInSeconds: number;
  collector: CollectorView;
}

export interface CycleView {
  id: number;
  startDate: string;
  endDate: string;
  status: string;
  totalSaved: number;
  daysSaved: number;
  fee: number;
  payoutAmount: number;
  daysLeft: number;
  /** Set once a payout exists for this cycle. PENDING = MoMo payout sent, waiting for MTN. */
  payoutStatus?: TxStatus | null;
}

export interface ContributionView {
  id: number;
  traderId: number;
  traderName: string;
  amount: number;
  method: Method;
  status: TxStatus;
  date: string;
  recordedAt: string;
  receiptCode: string;
  failureReason?: string;
}

export interface TraderSummary {
  id: number;
  name: string;
  phone: string;
  market: string | null;
  goods: string | null;
  dailyAmount: number;
  paidToday: boolean;
  todayAmount: number;
  todayStatus: TodayStatus;
  currentCycle: CycleView | null;
  cyclesDue: number;
  score: number | null;
  scoreBand: string | null;
}

export interface ScoreFactor {
  key: string;
  label: string;
  detail: string;
  points: number;
  maxPoints: number;
}

export interface ScoreResult {
  score?: number | null;
  band: string;
  bandLabel: string;
  enoughHistory: boolean;
  summary?: string;
  tip?: string;
  factors?: ScoreFactor[];
  /** Share of counted payments confirmed by MTN MoMo (not a score factor). Absent when nothing is counted yet. */
  momoVerifiedPct?: number | null;
  /** Problem reports from the trader. Payments with an open report don't count in the score. */
  openDisputes: number;
  totalDisputes: number;
}

export interface DisputeView {
  id: number;
  contributionId: number;
  receiptCode: string;
  amount: number;
  method: Method;
  paymentDate: string;
  traderId: number;
  traderName: string;
  reason: 'NOT_PAID' | 'WRONG_AMOUNT' | 'OTHER';
  reasonLabel: string;
  status: 'OPEN' | 'RESOLVED';
  createdAt: string;
  resolvedAt?: string;
  resolutionNote?: string;
}

export interface TraderDetail {
  summary: TraderSummary;
  joinedOn: string;
  pinSet: boolean;
  totalSavedAllTime: number;
  recent: ContributionView[];
  dueCycles: CycleView[];
  score: ScoreResult | null;
}

export interface RecordResult {
  contribution: ContributionView;
  cycle: CycleView;
  smsPreview: string | null;
  message: string;
}

export interface PayoutView {
  id: number;
  cycleId: number;
  grossAmount: number;
  fee: number;
  netAmount: number;
  method: Method;
  status: TxStatus;
  createdAt: string;
  message?: string;
}

export interface DaySummary {
  date: string;
  tradersTotal: number;
  tradersPaid: number;
  cashCollected: number;
  momoCollected: number;
  pendingMomo: number;
  contributions: number;
  notYetPaid: string[];
  entries: ContributionView[];
}
