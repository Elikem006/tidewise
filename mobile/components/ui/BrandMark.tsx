import { View } from 'react-native';
import { colors } from '@/theme';

/** The TideWise mark: a swatch of smock (fugu) stripes, as on the web pages. */
export function BrandMark({ size = 30 }: { size?: number }) {
  const unit = size / 9;
  const stripes = [colors.indigo, colors.paper, colors.indigo, colors.millet];
  const widths = [3, 2, 3, 1];
  return (
    <View
      accessibilityElementsHidden
      importantForAccessibility="no-hide-descendants"
      style={{
        width: size,
        height: size,
        borderRadius: size * 0.22,
        overflow: 'hidden',
        flexDirection: 'row',
        borderWidth: 1,
        borderColor: colors.indigo,
      }}
    >
      {stripes.map((c, i) => (
        <View key={i} style={{ width: widths[i] * unit, backgroundColor: c }} />
      ))}
    </View>
  );
}
