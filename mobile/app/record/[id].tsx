import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, KeyboardAvoidingView, Platform, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { router, useLocalSearchParams } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import * as Haptics from 'expo-haptics';
import { api, ApiError } from '@/services/api';
import { setLastReceipt } from '@/services/receiptStore';
import type { Method, RecordResult, TraderSummary } from '@/services/types';
import { amount2, firstName, ghs, parseAmount } from '@/services/format';
import { Screen } from '@/components/Screen';
import { TopBar } from '@/components/TopBar';
import { Banner, Button, Card, Field, Segmented, Skeleton, StatusPill } from '@/components/ui';
import { colors, fonts, radius, space, touch, type } from '@/theme';

const POLL_MS = 2000;
const POLL_LIMIT_MS = 2 * 60 * 1000;

type Phase =
  | { kind: 'form' }
  | { kind: 'confirmExtra'; message: string }
  | { kind: 'waiting'; contributionId: number; startedAt: number }
  | { kind: 'failed'; reason: string }
  | { kind: 'timeout'; contributionId: number }
  /** A MoMo request from earlier is still waiting for her approval (server code MOMO_PENDING). */
  | { kind: 'momoPending'; message: string; contributionId: number | null };

export default function RecordPayment() {
  const params = useLocalSearchParams<{ id: string; name?: string }>();
  const traderId = Number(params.id);

  const [trader, setTrader] = useState<TraderSummary | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [amountText, setAmountText] = useState('');
  const [method, setMethod] = useState<Method>('CASH');
  const [phase, setPhase] = useState<Phase>({ kind: 'form' });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // Once she has said "yes, another payment today", don't ask again on a retry (e.g. MoMo failed, take cash).
  const extraConfirmed = useRef(false);

  const loadTrader = useCallback(async () => {
    setLoadError(null);
    try {
      const d = await api.trader(traderId);
      setTrader(d.summary);
      setAmountText((prev) => prev || amount2(d.summary.dailyAmount));
    } catch (e) {
      if (!(e instanceof ApiError && e.kind === 'auth')) {
        setLoadError(e instanceof ApiError ? e.message : 'Could not load this trader.');
      }
    }
  }, [traderId]);

  useEffect(() => {
    loadTrader();
  }, [loadTrader]);

  const name = trader?.name ?? params.name ?? 'trader';
  const first = firstName(name);
  const amount = parseAmount(amountText);
  const amountError =
    amountText.length === 0
      ? 'Type the amount'
      : !Number.isFinite(amount) || amount <= 0
        ? 'Amount must be more than GHS 0'
        : amount > 5000
          ? 'That looks too high (max GHS 5,000)'
          : null;

  function showReceipt(r: RecordResult) {
    Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});
    setLastReceipt(r);
    router.replace('/receipt');
  }

  async function submit(opts: { confirmExtra?: boolean; method?: Method } = {}) {
    if (amountError) {
      setError(amountError);
      return;
    }
    const m = opts.method ?? method;
    if (opts.confirmExtra) extraConfirmed.current = true;
    setBusy(true);
    setError(null);
    try {
      const r = await api.record({ traderId, amount, method: m, confirmExtra: extraConfirmed.current || undefined });
      const st = r.contribution.status;
      if (st === 'COMPLETED') return showReceipt(r);
      if (st === 'PENDING') {
        setPhase({ kind: 'waiting', contributionId: r.contribution.id, startedAt: Date.now() });
      } else {
        Haptics.notificationAsync(Haptics.NotificationFeedbackType.Error).catch(() => {});
        setPhase({ kind: 'failed', reason: r.contribution.failureReason ?? r.message });
      }
    } catch (e) {
      if (e instanceof ApiError && e.code === 'ALREADY_PAID_TODAY') {
        Haptics.notificationAsync(Haptics.NotificationFeedbackType.Warning).catch(() => {});
        setPhase({ kind: 'confirmExtra', message: e.message });
      } else if (e instanceof ApiError && e.code === 'MOMO_PENDING') {
        Haptics.notificationAsync(Haptics.NotificationFeedbackType.Warning).catch(() => {});
        // Find the waiting payment so "Keep waiting" can watch it again.
        let pendingId: number | null = null;
        try {
          const today = await api.todaysContributions();
          pendingId = today.find((c) => c.traderId === traderId && c.status === 'PENDING')?.id ?? null;
        } catch {
          // still show the message; she can go back and try later
        }
        setPhase({ kind: 'momoPending', message: e.message, contributionId: pendingId });
      } else if (!(e instanceof ApiError && e.kind === 'auth')) {
        setError(e instanceof ApiError ? e.message : 'Could not save. Please try again.');
        setPhase({ kind: 'form' });
      }
    } finally {
      setBusy(false);
    }
  }

  // ── MoMo: poll every 2 s for up to 2 minutes ───────────────────────────
  const [elapsed, setElapsed] = useState(0);
  const [weakNetwork, setWeakNetwork] = useState(false);
  useEffect(() => {
    if (phase.kind !== 'waiting') return;
    // "stopped" is set when this screen closes or the phase changes; nothing may navigate after that.
    let stopped = false;
    let inFlight = false;
    const { contributionId, startedAt } = phase;

    const tick = async () => {
      if (stopped || inFlight) return;
      const ms = Date.now() - startedAt;
      setElapsed(ms);
      if (ms > POLL_LIMIT_MS) {
        stopped = true;
        setPhase({ kind: 'timeout', contributionId });
        return;
      }
      inFlight = true;
      try {
        const c = await api.contribution(contributionId);
        setWeakNetwork(false);
        if (stopped) return;
        if (c.status === 'COMPLETED') {
          // If this fetch fails on a weak network, the next tick simply tries again.
          const r = await api.receipt(contributionId);
          if (stopped) return;
          stopped = true;
          showReceipt(r);
        } else if (c.status === 'FAILED') {
          stopped = true;
          Haptics.notificationAsync(Haptics.NotificationFeedbackType.Error).catch(() => {});
          setPhase({ kind: 'failed', reason: c.failureReason ?? 'The MoMo payment did not go through.' });
        }
      } catch (e) {
        // Keep trying on a weak connection; a 401 already sent her to log in.
        if (e instanceof ApiError && e.kind === 'network') setWeakNetwork(true);
      } finally {
        inFlight = false;
      }
    };

    const timer = setInterval(tick, POLL_MS);
    tick();
    return () => {
      stopped = true;
      clearInterval(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [phase]);

  // ── Render ──────────────────────────────────────────────────────────────
  if (phase.kind === 'waiting' || phase.kind === 'timeout') {
    const secondsLeft = Math.max(0, Math.ceil((POLL_LIMIT_MS - elapsed) / 1000));
    return (
      <Screen>
        <TopBar title="MoMo payment" />
        <ScrollView contentContainerStyle={[styles.body, { alignItems: 'stretch' }]}>
          <View style={styles.momoIcon}>
            <Ionicons name="phone-portrait" size={56} color={colors.indigo} />
            {phase.kind === 'waiting' ? <ActivityIndicator size="large" color={colors.millet} style={styles.spinner} /> : null}
          </View>
          {phase.kind === 'waiting' ? (
            <>
              <Text style={[type.title, styles.center]} accessibilityLiveRegion="polite">
                Waiting for {first} to approve on her phone
              </Text>
              <Text style={[type.body, styles.center]}>
                {ghs(amount)} by MoMo. Ask her to enter her MoMo PIN.
              </Text>
              <Text style={[type.small, styles.center]}>Checking every 2 seconds · {secondsLeft}s</Text>
              {weakNetwork ? <Banner tone="warning" message="The connection is weak. Still checking…" /> : null}
            </>
          ) : (
            <>
              <Text style={[type.title, styles.center]}>No answer yet</Text>
              <Text style={[type.body, styles.center]}>
                {first} has not approved the MoMo payment. If she approves later, it is saved and she gets her SMS receipt.
              </Text>
              <Button
                title="Keep waiting"
                onPress={() => setPhase({ kind: 'waiting', contributionId: phase.contributionId, startedAt: Date.now() })}
              />
            </>
          )}
          <Button title="Back to traders" variant="outline" onPress={() => router.back()} />
        </ScrollView>
      </Screen>
    );
  }

  return (
    <Screen>
      <TopBar title="Record payment" />
      <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView contentContainerStyle={styles.body} keyboardShouldPersistTaps="handled">
          {loadError ? <Banner message={loadError} actionLabel="Try again" onAction={loadTrader} /> : null}

          {/* Who */}
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={`${name}. See savings and payout`}
            onPress={() => router.push({ pathname: '/trader/[id]', params: { id: String(traderId) } })}
            style={({ pressed }) => [styles.who, pressed && { backgroundColor: colors.mistSoft }]}
          >
            <View style={{ flex: 1, gap: 4 }}>
              <Text style={type.title} numberOfLines={2}>
                {name}
              </Text>
              {trader ? (
                <>
                  <Text style={type.small}>
                    {trader.goods ? `${trader.goods} · ` : ''}
                    {ghs(trader.dailyAmount)} a day
                  </Text>
                  <StatusPill status={trader.todayStatus} />
                </>
              ) : (
                <Skeleton width={180} height={18} />
              )}
            </View>
            <View style={styles.seeMore}>
              <Ionicons name="wallet-outline" size={22} color={colors.indigo} />
              <Text style={styles.seeMoreText}>Savings</Text>
            </View>
          </Pressable>

          {trader && trader.todayStatus !== 'NOT_PAID' && phase.kind === 'form' ? (
            <Banner
              tone="info"
              message={
                trader.todayStatus === 'PAID'
                  ? `${first} already paid ${ghs(trader.todayAmount)} today.`
                  : `A MoMo payment from ${first} is still waiting today.`
              }
            />
          ) : null}

          {/* How much */}
          <View style={{ gap: space.sm }}>
            <Field
              label="Amount (GHS)"
              big
              value={amountText}
              onChangeText={(v) => {
                setAmountText(v.replace(/[^0-9.]/g, ''));
                setError(null);
              }}
              keyboardType="decimal-pad"
              selectTextOnFocus
              editable={!busy && phase.kind === 'form'}
              error={amountText.length > 0 ? amountError : null}
            />
            {trader ? (
              <View style={styles.quick}>
                {[1, 2, 3].map((n) => {
                  const v = trader.dailyAmount * n;
                  const active = Math.abs(amount - v) < 0.001;
                  return (
                    <Pressable
                      key={n}
                      accessibilityRole="button"
                      accessibilityLabel={`${ghs(v)}${n > 1 ? `, ${n} days` : ', one day'}`}
                      disabled={busy || phase.kind !== 'form'}
                      onPress={() => setAmountText(amount2(v))}
                      style={[styles.chip, active && styles.chipActive]}
                    >
                      <Text style={[styles.chipText, active && { color: colors.paper }]}>{ghs(v).replace('GHS ', '')}</Text>
                      <Text style={[styles.chipSub, active && { color: colors.mist }]}>{n === 1 ? '1 day' : `${n} days`}</Text>
                    </Pressable>
                  );
                })}
              </View>
            ) : null}
          </View>

          {/* Cash or MoMo */}
          <View style={{ gap: space.xs }}>
            <Text style={type.label}>Paid with</Text>
            <Segmented<Method>
              label="Paid with"
              value={method}
              onChange={setMethod}
              disabled={busy || phase.kind !== 'form'}
              options={[
                { value: 'CASH', label: 'Cash', icon: (a) => <Ionicons name="cash-outline" size={26} color={a ? colors.paper : colors.indigo} /> },
                { value: 'MOMO', label: 'MoMo', icon: (a) => <Ionicons name="phone-portrait-outline" size={24} color={a ? colors.paper : colors.indigo} /> },
              ]}
            />
            {method === 'MOMO' ? <Text style={type.small}>{first} gets a prompt on her phone and approves with her MoMo PIN.</Text> : null}
          </View>

          {error ? <Banner message={error} /> : null}

          {phase.kind === 'confirmExtra' ? (
            <Card tone="gold" style={{ gap: space.md }}>
              <View style={{ flexDirection: 'row', gap: space.sm }}>
                <Ionicons name="alert-circle" size={28} color="#7A5200" />
                <Text style={[type.bodyStrong, { flex: 1 }]} accessibilityLiveRegion="polite">
                  {phase.message}
                </Text>
              </View>
              <Button
                title="Record another payment"
                subtitle={`${ghs(amount)} · ${method === 'CASH' ? 'Cash' : 'MoMo'}`}
                variant="primary"
                loading={busy}
                onPress={() => submit({ confirmExtra: true })}
              />
              <Button title="Cancel" variant="outline" disabled={busy} onPress={() => setPhase({ kind: 'form' })} />
            </Card>
          ) : phase.kind === 'momoPending' ? (
            <Card tone="gold" style={{ gap: space.md }}>
              <View style={{ flexDirection: 'row', gap: space.sm }}>
                <Ionicons name="time" size={28} color="#7A5200" />
                <View style={{ flex: 1, gap: 2 }}>
                  <Text style={type.bodyStrong}>MoMo payment still waiting</Text>
                  <Text style={type.body} accessibilityLiveRegion="polite">
                    {phase.message}
                  </Text>
                </View>
              </View>
              {/* Cancelling isn't offered: once MTN has sent the prompt, she could still approve it. */}
              <Text style={type.small}>
                It can't be cancelled from here. It ends by itself when {first} approves or declines it on her phone, or after
                10 minutes. Then you can take cash.
              </Text>
              {phase.contributionId != null ? (
                <Button
                  title="Keep waiting"
                  variant="primary"
                  onPress={() => setPhase({ kind: 'waiting', contributionId: phase.contributionId as number, startedAt: Date.now() })}
                />
              ) : null}
              <Button title="Cancel" variant="outline" onPress={() => setPhase({ kind: 'form' })} />
            </Card>
          ) : phase.kind === 'failed' ? (
            <Card tone="red" style={{ gap: space.md }}>
              <View style={{ flexDirection: 'row', gap: space.sm }}>
                <Ionicons name="close-circle" size={28} color={colors.kola} />
                <View style={{ flex: 1, gap: 2 }}>
                  <Text style={[type.bodyStrong, { color: colors.kola }]}>MoMo payment failed</Text>
                  <Text style={type.body} accessibilityLiveRegion="polite">
                    {phase.reason}
                  </Text>
                </View>
              </View>
              <Button
                title="Take cash instead"
                subtitle={ghs(amount)}
                variant="success"
                loading={busy}
                onPress={() => {
                  setMethod('CASH');
                  submit({ method: 'CASH' });
                }}
              />
              <Button title="Try MoMo again" variant="outline" disabled={busy} onPress={() => submit({ method: 'MOMO' })} />
              <Button title="Cancel" variant="ghost" size="secondary" disabled={busy} onPress={() => setPhase({ kind: 'form' })} />
            </Card>
          ) : (
            <Button
              title={method === 'CASH' ? 'Record payment' : 'Send MoMo request'}
              subtitle={amountError ? undefined : `${ghs(amount)} · ${method === 'CASH' ? 'Cash' : 'MoMo'}`}
              variant="success"
              loading={busy}
              disabled={!!amountError || !trader}
              onPress={() => submit()}
              style={{ minHeight: touch.main + 12 }}
            />
          )}
        </ScrollView>
      </KeyboardAvoidingView>
    </Screen>
  );
}

const styles = StyleSheet.create({
  body: { padding: space.lg, gap: space.lg, paddingBottom: space.xxxl },
  center: { textAlign: 'center' },
  who: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
    padding: space.md,
    borderRadius: radius.lg,
    borderWidth: 1.5,
    borderColor: colors.mist,
  },
  seeMore: { alignItems: 'center', justifyContent: 'center', minWidth: touch.main, minHeight: touch.main, gap: 2 },
  seeMoreText: { fontFamily: fonts.semibold, fontSize: 14, color: colors.indigo },
  quick: { flexDirection: 'row', gap: space.sm },
  chip: {
    flex: 1,
    minHeight: touch.main,
    borderWidth: 2,
    borderColor: colors.border,
    borderRadius: radius.md,
    alignItems: 'center',
    justifyContent: 'center',
    paddingVertical: space.xs,
  },
  chipActive: { backgroundColor: colors.indigo, borderColor: colors.indigo },
  chipText: { fontFamily: fonts.bold, fontSize: 19, color: colors.ink },
  chipSub: { fontFamily: fonts.medium, fontSize: 13, color: colors.muted },
  momoIcon: {
    alignSelf: 'center',
    width: 128,
    height: 128,
    borderRadius: 64,
    backgroundColor: colors.milletSoft,
    alignItems: 'center',
    justifyContent: 'center',
    marginTop: space.xl,
  },
  spinner: { position: 'absolute', bottom: -6, right: -6, transform: [{ scale: 1.2 }] },
});
