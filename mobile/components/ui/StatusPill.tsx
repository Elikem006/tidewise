import { StyleSheet, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { colors, fonts, radius, space } from '@/theme';
import type { TodayStatus } from '@/services/types';

// Colour + icon + one word, so the status reads at a glance even with little English.
const MAP: Record<TodayStatus, { label: string; bg: string; fg: string; icon: keyof typeof Ionicons.glyphMap }> = {
  PAID: { label: 'Paid', bg: colors.baobabSoft, fg: colors.baobab, icon: 'checkmark-circle' },
  PENDING: { label: 'Waiting', bg: colors.milletSoft, fg: '#7A5200', icon: 'time' },
  NOT_PAID: { label: 'Not yet', bg: colors.mistSoft, fg: colors.muted, icon: 'ellipse-outline' },
};

export function StatusPill({ status }: { status: TodayStatus }) {
  const s = MAP[status];
  return (
    <View style={[styles.pill, { backgroundColor: s.bg }]} accessible accessibilityLabel={`Today: ${s.label}`}>
      <Ionicons name={s.icon} size={18} color={s.fg} />
      <Text style={[styles.text, { color: s.fg }]}>{s.label}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  pill: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    paddingHorizontal: space.sm + 2,
    paddingVertical: 4,
    borderRadius: radius.pill,
    alignSelf: 'flex-start',
  },
  text: { fontFamily: fonts.bold, fontSize: 15 },
});
