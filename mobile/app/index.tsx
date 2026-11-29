import { useCallback, useMemo, useRef, useState } from 'react';
import { FlatList, Pressable, RefreshControl, StyleSheet, Text, View } from 'react-native';
import { router, useFocusEffect } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { api, ApiError } from '@/services/api';
import { clearSession } from '@/services/session';
import { useSession } from '@/hooks/useSession';
import type { DaySummary, TodayStatus, TraderSummary } from '@/services/types';
import { ghs, todayLong, firstName } from '@/services/format';
import { Screen } from '@/components/Screen';
import { Banner, BrandMark, Button, Field, ProgressBar, Skeleton, StatusPill } from '@/components/ui';
import { colors, fonts, radius, space, touch, type } from '@/theme';

// Unpaid first: those are the people she still has to visit today.
const ORDER: Record<TodayStatus, number> = { NOT_PAID: 0, PENDING: 1, PAID: 2 };

export default function Today() {
  const session = useSession();
  const [summary, setSummary] = useState<DaySummary | null>(null);
  const [traders, setTraders] = useState<TraderSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [refreshing, setRefreshing] = useState(false);
  const [query, setQuery] = useState('');
  const loadingRef = useRef(false);

  const load = useCallback(async (pull = false) => {
    if (loadingRef.current) return;
    loadingRef.current = true;
    if (pull) setRefreshing(true);
    try {
      const [s, t] = await Promise.all([api.daySummary(), api.traders()]);
      setSummary(s);
      setTraders(t);
      setError(null);
    } catch (e) {
      if (!(e instanceof ApiError && e.kind === 'auth')) {
        setError(e instanceof ApiError ? e.message : 'Could not load today. Please try again.');
      }
    } finally {
      loadingRef.current = false;
      setRefreshing(false);
    }
  }, []);

  // Reload every time she comes back to this screen (after recording, paying out or adding).
  useFocusEffect(
    useCallback(() => {
      load();
    }, [load]),
  );

  const list = useMemo(() => {
    if (!traders) return [];
    const q = query.trim().toLowerCase();
    return traders
      .filter((t) => !q || t.name.toLowerCase().includes(q) || (t.goods ?? '').toLowerCase().includes(q) || t.phone.includes(q))
      .sort((a, b) => ORDER[a.todayStatus] - ORDER[b.todayStatus] || a.name.localeCompare(b.name));
  }, [traders, query]);

  const collector = session?.collector;

  const header = (
    <View style={{ gap: space.lg, paddingBottom: space.md }}>
      <View style={styles.topRow}>
        <BrandMark size={34} />
        <View style={{ flex: 1 }}>
          <Text style={type.heading} numberOfLines={1}>
            Hello, {collector ? firstName(collector.name.replace(/^Hajia\s+/i, '')) : 'collector'}
          </Text>
          <Text style={type.small} numberOfLines={1}>
            {collector?.market ?? 'TideWise'} · {todayLong()}
          </Text>
        </View>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="Log out"
          onPress={() => clearSession()}
          style={({ pressed }) => [styles.iconBtn, pressed && { backgroundColor: colors.mist }]}
        >
          <Ionicons name="log-out-outline" size={26} color={colors.muted} />
        </Pressable>
      </View>

      <SummaryCard summary={summary} />

      {error ? <Banner message={error} actionLabel="Try again" onAction={() => load()} /> : null}

      <View style={styles.searchRow}>
        <View style={{ flex: 1 }}>
          <Field
            label="Find a trader"
            value={query}
            onChangeText={setQuery}
            placeholder="Name or goods"
            autoCorrect={false}
            returnKeyType="search"
            clearButtonMode="while-editing"
          />
        </View>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="Add trader"
          onPress={() => router.push('/add-trader')}
          style={({ pressed }) => [styles.addBtn, pressed && { opacity: 0.85 }]}
        >
          <Ionicons name="person-add" size={24} color={colors.ink} />
          <Text style={styles.addText}>Add</Text>
        </Pressable>
      </View>
    </View>
  );

  return (
    <Screen bottom={false}>
      <FlatList
        data={traders ? list : []}
        keyExtractor={(t) => String(t.id)}
        renderItem={({ item }) => <TraderRow t={item} />}
        ListHeaderComponent={header}
        ListEmptyComponent={
          !traders ? (
            <View style={{ gap: space.md }}>
              {[0, 1, 2, 3].map((i) => (
                <Skeleton key={i} height={84} />
              ))}
            </View>
          ) : traders.length === 0 ? (
            <View style={styles.empty}>
              <Ionicons name="people-outline" size={48} color={colors.muted} />
              <Text style={type.heading}>No traders yet</Text>
              <Text style={[type.body, { textAlign: 'center' }]}>Add the women who save with you to start recording.</Text>
              <Button title="Add trader" onPress={() => router.push('/add-trader')} variant="gold" />
            </View>
          ) : (
            <View style={styles.empty}>
              <Text style={type.body}>No trader matches “{query}”.</Text>
            </View>
          )
        }
        ListFooterComponent={
          traders && traders.length > 0 ? (
            <Text style={[type.small, { textAlign: 'center', marginTop: space.xl }]}>Prototype with sample data</Text>
          ) : null
        }
        ItemSeparatorComponent={() => <View style={{ height: space.sm }} />}
        contentContainerStyle={styles.listBody}
        keyboardShouldPersistTaps="handled"
        refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => load(true)} colors={[colors.indigo]} tintColor={colors.indigo} />}
      />
    </Screen>
  );
}

function SummaryCard({ summary }: { summary: DaySummary | null }) {
  if (!summary) return <Skeleton height={168} style={{ borderRadius: radius.xl }} />;
  const allPaid = summary.tradersTotal > 0 && summary.tradersPaid >= summary.tradersTotal;
  return (
    <View style={styles.summary} accessible accessibilityLabel={`${summary.tradersPaid} of ${summary.tradersTotal} paid today. Cash ${ghs(summary.cashCollected)}. MoMo ${ghs(summary.momoCollected)}.`}>
      <Text style={styles.summaryLabel}>TODAY</Text>
      <Text style={styles.summaryBig}>
        {summary.tradersPaid} of {summary.tradersTotal} paid
      </Text>
      <ProgressBar value={summary.tradersPaid} max={summary.tradersTotal} color={allPaid ? '#7FD29B' : colors.millet} track="rgba(255,255,255,0.18)" height={12} />
      <View style={styles.money}>
        <View style={{ flex: 1 }}>
          <View style={styles.moneyHead}>
            <Ionicons name="cash-outline" size={20} color={colors.millet} />
            <Text style={styles.summaryLabel}>CASH IN HAND</Text>
          </View>
          <Text style={styles.summaryAmount}>{ghs(summary.cashCollected)}</Text>
        </View>
        <View style={styles.divider} />
        <View style={{ flex: 1 }}>
          <View style={styles.moneyHead}>
            <Ionicons name="phone-portrait-outline" size={20} color={colors.millet} />
            <Text style={styles.summaryLabel}>MOMO</Text>
          </View>
          <Text style={styles.summaryAmount}>{ghs(summary.momoCollected)}</Text>
        </View>
      </View>
      {summary.pendingMomo > 0 ? <Text style={styles.pending}>Waiting on MoMo: {ghs(summary.pendingMomo)}</Text> : null}
    </View>
  );
}

function TraderRow({ t }: { t: TraderSummary }) {
  const paid = t.todayStatus === 'PAID';
  return (
    <View style={[styles.row, paid && styles.rowPaid]}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`${t.name}, ${t.goods ?? ''}, ${ghs(t.dailyAmount)} a day. Today: ${t.todayStatus === 'PAID' ? 'paid' : t.todayStatus === 'PENDING' ? 'waiting' : 'not yet'}.`}
        accessibilityHint="Opens record payment"
        onPress={() => router.push({ pathname: '/record/[id]', params: { id: String(t.id), name: t.name } })}
        style={({ pressed }) => [styles.rowMain, pressed && { backgroundColor: colors.mistSoft }]}
      >
        <View style={[styles.avatar, { backgroundColor: paid ? colors.baobab : t.todayStatus === 'PENDING' ? colors.millet : colors.indigo }]}>
          <Text style={styles.avatarText}>{t.name.charAt(0)}</Text>
        </View>
        <View style={{ flex: 1, gap: 2 }}>
          <Text style={styles.name} numberOfLines={1}>
            {t.name}
          </Text>
          <Text style={type.small} numberOfLines={1}>
            {t.goods ? `${t.goods} · ` : ''}
            {ghs(t.dailyAmount)} a day
          </Text>
          <View style={{ flexDirection: 'row', gap: space.xs, flexWrap: 'wrap', marginTop: 2 }}>
            <StatusPill status={t.todayStatus} />
            {t.cyclesDue > 0 ? (
              <View style={styles.duePill}>
                <Ionicons name="wallet" size={16} color={colors.ink} />
                <Text style={styles.dueText}>Payout due</Text>
              </View>
            ) : null}
          </View>
        </View>
      </Pressable>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`Details for ${t.name}`}
        onPress={() => router.push({ pathname: '/trader/[id]', params: { id: String(t.id) } })}
        style={({ pressed }) => [styles.detailBtn, pressed && { backgroundColor: colors.mist }]}
      >
        <Ionicons name="chevron-forward" size={28} color={colors.indigo} />
      </Pressable>
    </View>
  );
}

const styles = StyleSheet.create({
  listBody: { padding: space.lg, paddingBottom: space.xxxl },
  topRow: { flexDirection: 'row', alignItems: 'center', gap: space.md },
  iconBtn: { width: touch.min + 4, height: touch.min + 4, borderRadius: 999, alignItems: 'center', justifyContent: 'center' },
  summary: { backgroundColor: colors.indigo, borderRadius: radius.xl, padding: space.xl, gap: space.md },
  summaryLabel: { fontFamily: fonts.bold, fontSize: 13, letterSpacing: 1, color: '#C7CDE6' },
  summaryBig: { fontFamily: fonts.heavy, fontSize: 36, lineHeight: 40, color: colors.paper },
  summaryAmount: { fontFamily: fonts.bold, fontSize: 22, color: colors.paper, marginTop: 2 },
  money: { flexDirection: 'row', gap: space.lg, marginTop: space.xs },
  moneyHead: { flexDirection: 'row', alignItems: 'center', gap: 6 },
  divider: { width: 1, backgroundColor: 'rgba(255,255,255,0.2)' },
  pending: { fontFamily: fonts.semibold, fontSize: 16, color: colors.millet },
  searchRow: { flexDirection: 'row', alignItems: 'flex-end', gap: space.sm },
  addBtn: {
    minHeight: touch.main,
    paddingHorizontal: space.lg,
    borderRadius: radius.md,
    backgroundColor: colors.millet,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  addText: { fontFamily: fonts.bold, fontSize: 18, color: colors.ink },
  row: {
    flexDirection: 'row',
    alignItems: 'stretch',
    borderWidth: 1.5,
    borderColor: colors.mist,
    borderRadius: radius.lg,
    backgroundColor: colors.paper,
    overflow: 'hidden',
  },
  rowPaid: { backgroundColor: '#FAFCFA' },
  rowMain: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: space.md, padding: space.md, minHeight: 84 },
  avatar: { width: 48, height: 48, borderRadius: 24, alignItems: 'center', justifyContent: 'center' },
  avatarText: { fontFamily: fonts.bold, fontSize: 22, color: colors.paper },
  name: { fontFamily: fonts.bold, fontSize: 20, color: colors.ink },
  duePill: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    paddingHorizontal: space.sm + 2,
    paddingVertical: 4,
    borderRadius: radius.pill,
    backgroundColor: colors.millet,
  },
  dueText: { fontFamily: fonts.bold, fontSize: 15, color: colors.ink },
  detailBtn: {
    width: 60,
    alignItems: 'center',
    justifyContent: 'center',
    borderLeftWidth: 1.5,
    borderLeftColor: colors.mist,
  },
  empty: { alignItems: 'center', gap: space.md, paddingVertical: space.xxl },
});
