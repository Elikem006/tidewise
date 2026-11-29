import { StyleSheet, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { colors, radius, space, type } from '@/theme';
import { Button } from './Button';

type Tone = 'error' | 'info' | 'success' | 'warning';

const TONES: Record<Tone, { bg: string; fg: string; border: string; icon: keyof typeof Ionicons.glyphMap }> = {
  error: { bg: colors.kolaSoft, fg: colors.kola, border: colors.kola, icon: 'alert-circle' },
  warning: { bg: colors.milletSoft, fg: '#7A5200', border: colors.millet, icon: 'warning' },
  info: { bg: colors.mistSoft, fg: colors.indigo, border: colors.mist, icon: 'information-circle' },
  success: { bg: colors.baobabSoft, fg: colors.baobab, border: colors.baobab, icon: 'checkmark-circle' },
};

export function Banner({
  tone = 'error',
  title,
  message,
  actionLabel,
  onAction,
}: {
  tone?: Tone;
  title?: string;
  message: string;
  actionLabel?: string;
  onAction?: () => void;
}) {
  const t = TONES[tone];
  return (
    <View
      style={[styles.box, { backgroundColor: t.bg, borderColor: t.border }]}
      accessibilityRole={tone === 'error' ? 'alert' : undefined}
      accessibilityLiveRegion="polite"
    >
      <View style={styles.row}>
        <Ionicons name={t.icon} size={26} color={t.fg} />
        <View style={{ flex: 1, gap: 2 }}>
          {title ? <Text style={[type.bodyStrong, { color: t.fg }]}>{title}</Text> : null}
          <Text style={type.body}>{message}</Text>
        </View>
      </View>
      {actionLabel && onAction ? <Button title={actionLabel} onPress={onAction} variant="outline" size="secondary" /> : null}
    </View>
  );
}

const styles = StyleSheet.create({
  box: { borderWidth: 1.5, borderRadius: radius.lg, padding: space.lg, gap: space.md },
  row: { flexDirection: 'row', gap: space.md, alignItems: 'flex-start' },
});
