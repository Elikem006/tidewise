import { useCallback, useEffect, useState } from 'react';
import { StyleSheet, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import * as Haptics from 'expo-haptics';
import { api, ApiError } from '@/services/api';
import type { DisputeView } from '@/services/types';
import { ghs, shortDate } from '@/services/format';
import { Banner, Button, Card, Field } from '@/components/ui';
import { colors, fonts, radius, space, type } from '@/theme';

/**
 * Problem reports the trader made on USSD (option 6). Open ones first, each with a simple
 * "Mark resolved" step that asks for a short note. Hidden when she has never reported anything.
 */
export function DisputesCard({ traderId, reloadKey, onResolved }: { traderId: number; reloadKey: unknown; onResolved: () => void }) {
  const [list, setList] = useState<DisputeView[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setList(await api.disputes(traderId));
      setError(null);
    } catch (e) {
      if (!(e instanceof ApiError && e.kind === 'auth')) setError(e instanceof ApiError ? e.message : 'Could not load problem reports.');
    }
  }, [traderId]);

  useEffect(() => {
    load();
  }, [load, reloadKey]);

  if (error) return <Banner message={error} actionLabel="Try again" onAction={load} />;
  if (!list || list.length === 0) return null;

  const sorted = [...list].sort((a, b) => (a.status === b.status ? 0 : a.status === 'OPEN' ? -1 : 1));
  const open = list.filter((d) => d.status === 'OPEN').length;

  return (
    <Card tone={open > 0 ? 'red' : 'plain'} style={{ gap: space.md }}>
      <View style={styles.head}>
        <Ionicons name="flag" size={24} color={open > 0 ? colors.kola : colors.muted} />
        <Text style={[type.heading, { flex: 1 }]}>Problem reports</Text>
        <Text style={type.small}>
          {open} open · {list.length} total
        </Text>
      </View>
      {open > 0 ? <Text style={type.small}>Reported payments don't count in her score until you resolve them.</Text> : null}
      {sorted.map((d) => (
        <DisputeRow
          key={d.id}
          d={d}
          onResolved={() => {
            load();
            onResolved();
          }}
        />
      ))}
    </Card>
  );
}

function DisputeRow({ d, onResolved }: { d: DisputeView; onResolved: () => void }) {
  const [resolving, setResolving] = useState(false);
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const isOpen = d.status === 'OPEN';

  async function save() {
    if (!note.trim()) {
      setError('Write a short note on how it was resolved.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await api.resolveDispute(d.id, note.trim());
      Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});
      setResolving(false);
      onResolved();
    } catch (e) {
      if (!(e instanceof ApiError && e.kind === 'auth')) setError(e instanceof ApiError ? e.message : 'Could not save. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <View style={styles.row}>
      <View style={styles.rowHead}>
        <View style={[styles.pill, { backgroundColor: isOpen ? colors.kola : colors.baobabSoft }]}>
          <Text style={[styles.pillText, { color: isOpen ? colors.paper : colors.baobab }]}>{isOpen ? 'Open' : 'Resolved'}</Text>
        </View>
        <Text style={type.bodyStrong}>{d.reasonLabel}</Text>
        <Text style={[type.small, { marginLeft: 'auto' }]}>Ref {d.id}</Text>
      </View>
      <Text style={type.body}>
        Receipt <Text style={styles.code}>{d.receiptCode}</Text> · {ghs(d.amount)} · {shortDate(d.paymentDate)}
      </Text>
      <Text style={type.small}>Reported {shortDate(d.createdAt.slice(0, 10))}</Text>
      {!isOpen && d.resolutionNote ? <Text style={[type.small, { color: colors.ink }]}>Note: {d.resolutionNote}</Text> : null}
      {isOpen && !resolving ? (
        <Button title="Mark resolved" variant="outline" size="secondary" onPress={() => setResolving(true)} />
      ) : null}
      {isOpen && resolving ? (
        <View style={{ gap: space.sm }}>
          <Field
            label="What did you find?"
            value={note}
            onChangeText={setNote}
            placeholder="e.g. Checked with her, the amount was right"
            maxLength={300}
            multiline
            editable={!busy}
            error={error}
          />
          <Button title="Save and resolve" variant="success" size="secondary" loading={busy} onPress={save} />
          <Button title="Cancel" variant="ghost" size="secondary" disabled={busy} onPress={() => setResolving(false)} />
        </View>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  head: { flexDirection: 'row', alignItems: 'center', gap: space.sm },
  row: { gap: 4, paddingTop: space.md, borderTopWidth: 1, borderTopColor: colors.mist },
  rowHead: { flexDirection: 'row', alignItems: 'center', gap: space.sm },
  pill: { borderRadius: radius.pill, paddingHorizontal: space.sm + 2, paddingVertical: 3 },
  pillText: { fontFamily: fonts.bold, fontSize: 14 },
  code: { fontFamily: fonts.bold, color: colors.indigo, letterSpacing: 1 },
});
