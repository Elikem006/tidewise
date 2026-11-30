import { useCallback, useState } from 'react';
import { RefreshControl, ScrollView, StyleSheet, Text, View } from 'react-native';
import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import * as Haptics from 'expo-haptics';
import { api, ApiError } from '@/services/api';
import type { ContributionView, CycleView, Method, PayoutView, ScoreResult, TraderDetail } from '@/services/types';
import { firstName, ghs, shortDate, timeOf } from '@/services/format';
import { Screen } from '@/components/Screen';
import { TopBar } from '@/components/TopBar';
import { DisputesCard } from '@/components/DisputesCard';
import { Banner, Button, Card, ProgressBar, Segmented, Skeleton, StatusPill } from '@/components/ui';
import { colors, fonts, radius, space, type } from '@/theme';

const BAND_COLORS: Record<string, string> = {
  A: colors.baobab,
  B: '#3D7FA8',
  C: '#946500', // darker millet: plain millet is too faint as text on white in sunlight
  D: colors.kola,
  NEW: colors.muted,
};

export default function TraderScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const traderId = Number(id);
  const [d, setD] = useState<TraderDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [refreshing, setRefreshing] = useState(false);

  // Payout flow
  const [confirming, setConfirming] = useState(false);
  const [payMethod, setPayMethod] = useState<Method>('CASH');
  const [paying, setPaying] = useState(false);
  const [payError, setPayError] = useState<string | null>(null);
  const [payResult, setPayResult] = useState<PayoutView | null>(null);

  const load = useCallback(
    async (pull = false) => {
      if (pull) setRefreshing(true);
      try {
        setD(await api.trader(traderId));
        setError(null);
      } catch (e) {
        if (!(e instanceof ApiError && e.kind === 'auth')) setError(e instanceof ApiError ? e.message : 'Could not load this trader.');
      } finally {
        setRefreshing(false);
      }
    },
    [traderId],
  );

  useFocusEffect(
    useCallback(() => {
      load();
    }, [load]),
  );

  async function payOut() {
    setPaying(true);
    setPayError(null);
    try {
      const p = await api.payout(traderId, payMethod);
      Haptics.notificationAsync(
        p.status === 'FAILED' ? Haptics.NotificationFeedbackType.Error : Haptics.NotificationFeedbackType.Success,
      ).catch(() => {});
      setPayResult(p);
      setConfirming(false);
      await load();
    } catch (e) {
      if (!(e instanceof ApiError && e.kind === 'auth')) setPayError(e instanceof ApiError ? e.message : 'Could not pay out. Please try again.');
    } finally {
      setPaying(false);
    }
  }

  if (!d) {
    return (
      <Screen>
        <TopBar title="Trader" />
        <View style={styles.body}>
          {error ? (
            <Banner message={error} actionLabel="Try again" onAction={() => load()} />
          ) : (
            <>
              <Skeleton height={90} />
              <Skeleton height={180} />
              <Skeleton height={220} />
            </>
          )}
        </View>
      </Screen>
    );
  }

  const s = d.summary;
  const first = firstName(s.name);
  const due: CycleView | undefined = d.dueCycles[0];
  const cycle = s.currentCycle;
  const payoutCycle = due ?? cycle;
  const early = !due;
  const payoutPending = due?.payoutStatus === 'PENDING';
  const canPayOut = !!payoutCycle && payoutCycle.totalSaved > 0;

  // The confirm step appears right where she tapped "Pay out", not further down the page.
  const confirmCard =
    confirming && payoutCycle ? (
          <Card tone={early ? 'plain' : 'gold'} style={{ gap: space.md, borderColor: colors.millet, borderWidth: 2 }}>
            <Text style={type.heading}>
              Pay {first} {ghs(payoutCycle.payoutAmount)}?
            </Text>
            {early ? (
              <Banner
                tone="warning"
                message={`This closes her cycle today, early. Your fee of ${ghs(payoutCycle.fee)} is taken and a new cycle starts.`}
              />
            ) : null}
            <CycleNumbers c={payoutCycle} />
            <View style={{ gap: space.xs }}>
              <Text style={type.label}>Pay with</Text>
              <Segmented<Method>
                label="Pay with"
                value={payMethod}
                onChange={setPayMethod}
                disabled={paying}
                options={[
                  { value: 'CASH', label: 'Cash', icon: (a) => <Ionicons name="cash-outline" size={26} color={a ? colors.paper : colors.indigo} /> },
                  { value: 'MOMO', label: 'MoMo', icon: (a) => <Ionicons name="phone-portrait-outline" size={24} color={a ? colors.paper : colors.indigo} /> },
                ]}
              />
            </View>
            {payError ? <Banner message={payError} /> : null}
            <Button title={`Yes, pay out ${ghs(payoutCycle.payoutAmount)}`} variant="gold" loading={paying} onPress={payOut} />
            <Button
              title="Cancel"
              variant="outline"
              size="secondary"
              disabled={paying}
              onPress={() => {
                setConfirming(false);
                setPayError(null);
              }}
            />
          </Card>
    ) : null;

  return (
    <Screen>
      <TopBar title={s.name} />
      <ScrollView
        contentContainerStyle={styles.body}
        refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => load(true)} colors={[colors.indigo]} />}
      >
        {error ? <Banner message={error} actionLabel="Try again" onAction={() => load()} /> : null}

        {/* Who */}
        <View style={{ gap: 4 }}>
          <Text style={type.title}>{s.name}</Text>
          <Text style={type.small}>
            {s.goods ? `${s.goods} · ` : ''}
            {s.phone} · {ghs(s.dailyAmount)} a day
          </Text>
          <Text style={type.small}>
            Saving since {shortDate(d.joinedOn)} · {ghs(d.totalSavedAllTime)} saved in total
          </Text>
          <View style={{ flexDirection: 'row', gap: space.sm, marginTop: space.xs, flexWrap: 'wrap' }}>
            <StatusPill status={s.todayStatus} />
            {d.score && d.score.openDisputes > 0 ? (
              <View style={styles.disputeBadge} accessible accessibilityLabel={`${d.score.openDisputes} open problem reports`}>
                <Ionicons name="flag" size={16} color={colors.paper} />
                <Text style={styles.disputeBadgeText}>
                  {d.score.openDisputes} problem {d.score.openDisputes === 1 ? 'report' : 'reports'}
                </Text>
              </View>
            ) : null}
          </View>
        </View>

        {payResult ? (
          <Banner
            tone={payResult.status === 'FAILED' ? 'error' : payResult.status === 'PENDING' ? 'warning' : 'success'}
            title={payResult.status === 'COMPLETED' ? `Paid out ${ghs(payResult.netAmount)}` : undefined}
            message={payResult.message ?? ''}
          />
        ) : null}

        <Button
          title="Record payment"
          variant="success"
          icon={<Ionicons name="add-circle" size={26} color={colors.paper} />}
          onPress={() => router.push({ pathname: '/record/[id]', params: { id: String(s.id), name: s.name } })}
        />

        {/* Payout due: make it impossible to miss */}
        {due && payoutPending ? (
          // The server says a MoMo payout for this cycle is already on its way: never offer "Pay out" again.
          <Card tone="gold" style={{ gap: space.md }}>
            <View style={{ flexDirection: 'row', gap: space.sm, alignItems: 'center' }}>
              <Ionicons name="time" size={28} color={colors.ink} />
              <Text style={[type.heading, { flex: 1 }]}>MoMo payout on its way</Text>
            </View>
            <Text style={type.body}>
              {ghs(due.payoutAmount)} was sent to {first}'s MoMo. Waiting for MTN to confirm. She gets an SMS when it lands.
            </Text>
            <Button title="Check again" variant="outline" size="secondary" onPress={() => load()} />
          </Card>
        ) : due && !confirming ? (
          <Card tone="gold" style={{ gap: space.md }}>
            <View style={{ flexDirection: 'row', gap: space.sm, alignItems: 'center' }}>
              <Ionicons name="wallet" size={28} color={colors.ink} />
              <Text style={[type.heading, { flex: 1 }]}>Cycle finished. Time to pay {first}.</Text>
            </View>
            {due.payoutStatus === 'FAILED' ? <Banner tone="warning" message="The last MoMo payout failed. You can try again or pay in cash." /> : null}
            <CycleNumbers c={due} />
            <Button title={`Pay out ${ghs(due.payoutAmount)}`} variant="gold" onPress={() => setConfirming(true)} />
          </Card>
        ) : null}

        {confirming && !early ? confirmCard : null}

        {/* Current cycle */}
        {cycle ? (
          <Card style={{ gap: space.md }}>
            <View style={styles.cardHead}>
              <Text style={type.heading}>This cycle</Text>
              <Text style={type.small}>
                {shortDate(cycle.startDate)} – {shortDate(cycle.endDate)}
              </Text>
            </View>
            <ProgressBar value={cycle.daysSaved} max={Math.max(cycle.daysSaved + cycle.daysLeft, 1)} />
            <Text style={type.body}>
              {cycle.daysSaved} days saved · {cycle.daysLeft} {cycle.daysLeft === 1 ? 'day' : 'days'} left
            </Text>
            <CycleNumbers c={cycle} />
            {early && !confirming && canPayOut ? (
              <Button title="Pay out early" variant="outline" size="secondary" onPress={() => setConfirming(true)} />
            ) : null}
          </Card>
        ) : null}

        {confirming && early ? confirmCard : null}

        <DisputesCard traderId={s.id} reloadKey={d} onResolved={() => load()} />

        <ScoreCard score={d.score} />

        {/* Recent payments */}
        <Card style={{ gap: space.sm }}>
          <Text style={type.heading}>Recent payments</Text>
          {d.recent.length === 0 ? <Text style={type.body}>No payments yet.</Text> : null}
          {d.recent.map((c) => (
            <PaymentRow key={c.id} c={c} />
          ))}
        </Card>

        <Text style={[type.small, { textAlign: 'center' }]}>Prototype with sample data</Text>
      </ScrollView>
    </Screen>
  );
}

function CycleNumbers({ c }: { c: CycleView }) {
  return (
    <View style={styles.numbers}>
      <View style={styles.num}>
        <Text style={type.body}>Saved</Text>
        <Text style={styles.numVal}>{ghs(c.totalSaved)}</Text>
      </View>
      <View style={styles.num}>
        <Text style={type.body}>Your fee</Text>
        <Text style={styles.numVal}>− {ghs(c.fee)}</Text>
      </View>
      <View style={[styles.num, styles.numTotal]}>
        <Text style={type.bodyStrong}>She gets</Text>
        <Text style={[styles.numVal, { color: colors.baobab, fontSize: 21 }]}>{ghs(c.payoutAmount)}</Text>
      </View>
    </View>
  );
}

function ScoreCard({ score }: { score: ScoreResult | null }) {
  if (!score) return null;
  const band = score.band ?? 'NEW';
  const color = BAND_COLORS[band] ?? colors.indigo;
  const hasScore = score.score !== null && score.score !== undefined;
  return (
    <Card style={{ gap: space.md }}>
      <Text style={type.heading}>TideWise score</Text>
      <View style={styles.scoreRow}>
        <View style={[styles.scoreCircle, { borderColor: color }]}>
          <Text style={[styles.scoreNum, { color }]}>{hasScore ? score.score : '–'}</Text>
          <Text style={type.small}>{hasScore ? 'of 100' : 'new'}</Text>
        </View>
        <View style={{ flex: 1, gap: 4 }}>
          <View style={[styles.bandPill, { backgroundColor: color }]}>
            <Text style={styles.bandText}>{band === 'NEW' ? 'NEW' : `Band ${band}`}</Text>
          </View>
          <Text style={type.bodyStrong}>{score.bandLabel}</Text>
          {score.summary ? <Text style={type.small}>{score.summary}</Text> : null}
        </View>
      </View>
      {(score.factors ?? []).map((f) => (
        <View key={f.key} style={{ gap: 4 }} accessible accessibilityLabel={`${f.label}: ${f.points} of ${f.maxPoints} points. ${f.detail}`}>
          <View style={styles.factorHead}>
            <Text style={type.bodyStrong}>{f.label}</Text>
            <Text style={type.bodyStrong}>
              {f.points}
              <Text style={type.small}>/{f.maxPoints}</Text>
            </Text>
          </View>
          <ProgressBar value={f.points} max={f.maxPoints} color={colors.indigo} height={8} />
          <Text style={type.small}>{f.detail}</Text>
        </View>
      ))}
      {score.momoVerifiedPct != null ? (
        <View style={styles.factorHead} accessible accessibilityLabel={`${score.momoVerifiedPct} percent of payments verified by MoMo`}>
          <Text style={type.body}>Verified by MoMo</Text>
          <Text style={type.bodyStrong}>{score.momoVerifiedPct}% of payments</Text>
        </View>
      ) : null}
      {score.tip ? (
        <View style={styles.tip}>
          <Ionicons name="bulb-outline" size={20} color="#7A5200" />
          <Text style={[type.small, { color: colors.ink, flex: 1 }]}>{score.tip}</Text>
        </View>
      ) : null}
      <Text style={type.small}>Describes saving behaviour. It is not a credit decision.</Text>
    </Card>
  );
}

function PaymentRow({ c }: { c: ContributionView }) {
  const failed = c.status === 'FAILED';
  const pending = c.status === 'PENDING';
  return (
    <View style={styles.payRow}>
      <Ionicons
        name={c.method === 'MOMO' ? 'phone-portrait-outline' : 'cash-outline'}
        size={22}
        color={failed ? colors.kola : colors.muted}
      />
      <View style={{ flex: 1 }}>
        <Text style={[type.bodyStrong, failed && { color: colors.kola, textDecorationLine: 'line-through' }]}>{ghs(c.amount)}</Text>
        <Text style={type.small}>
          {shortDate(c.date)} {timeOf(c.recordedAt)} · {c.method === 'MOMO' ? 'MoMo' : 'Cash'}
          {failed ? ' · failed' : pending ? ' · waiting' : ''}
        </Text>
      </View>
      <Text style={styles.payCode}>{c.receiptCode}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  body: { padding: space.lg, gap: space.lg, paddingBottom: space.xxxl },
  disputeBadge: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    paddingHorizontal: space.sm + 2,
    paddingVertical: 4,
    borderRadius: radius.pill,
    backgroundColor: colors.kola,
  },
  disputeBadgeText: { fontFamily: fonts.bold, fontSize: 15, color: colors.paper },
  cardHead: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'baseline', flexWrap: 'wrap', gap: space.xs },
  numbers: { gap: space.xs },
  num: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'baseline' },
  numTotal: { borderTopWidth: 1.5, borderTopColor: colors.border, paddingTop: space.xs, marginTop: 2 },
  numVal: { fontFamily: fonts.bold, fontSize: 19, color: colors.ink },
  scoreRow: { flexDirection: 'row', alignItems: 'center', gap: space.lg },
  scoreCircle: { width: 104, height: 104, borderRadius: 52, borderWidth: 6, alignItems: 'center', justifyContent: 'center' },
  scoreNum: { fontFamily: fonts.heavy, fontSize: 38, lineHeight: 42 },
  bandPill: { alignSelf: 'flex-start', borderRadius: radius.pill, paddingHorizontal: space.md, paddingVertical: 3 },
  bandText: { fontFamily: fonts.bold, fontSize: 15, color: colors.paper },
  factorHead: { flexDirection: 'row', justifyContent: 'space-between' },
  tip: { flexDirection: 'row', gap: space.sm, backgroundColor: colors.milletSoft, borderRadius: radius.md, padding: space.md },
  payRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
    paddingVertical: space.sm,
    borderTopWidth: 1,
    borderTopColor: colors.mist,
  },
  payCode: { fontFamily: fonts.bold, fontSize: 16, letterSpacing: 1, color: colors.indigo },
});
