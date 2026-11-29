import { View } from 'react-native';
import { colors, radius } from '@/theme';

export function ProgressBar({
  value,
  max,
  color = colors.millet,
  height = 10,
  track = colors.mist,
}: {
  value: number;
  max: number;
  color?: string;
  height?: number;
  track?: string;
}) {
  const pct = max > 0 ? Math.max(0, Math.min(1, value / max)) : 0;
  return (
    <View
      accessibilityRole="progressbar"
      accessibilityValue={{ min: 0, max, now: value }}
      style={{ height, borderRadius: radius.pill, backgroundColor: track, overflow: 'hidden' }}
    >
      <View style={{ width: `${pct * 100}%`, height: '100%', backgroundColor: color, borderRadius: radius.pill }} />
    </View>
  );
}
