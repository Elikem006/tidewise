import { ReactNode } from 'react';
import { StyleProp, StyleSheet, View, ViewStyle } from 'react-native';
import { colors, radius, space } from '@/theme';

type Tone = 'plain' | 'indigo' | 'gold' | 'green' | 'red';

const TONES: Record<Tone, ViewStyle> = {
  plain: {},
  indigo: { backgroundColor: colors.indigo, borderColor: colors.indigo },
  gold: { backgroundColor: colors.milletSoft, borderColor: colors.millet },
  green: { backgroundColor: colors.baobabSoft, borderColor: colors.baobab },
  red: { backgroundColor: colors.kolaSoft, borderColor: colors.kola },
};

export function Card({ children, style, tone = 'plain' }: { children: ReactNode; style?: StyleProp<ViewStyle>; tone?: Tone }) {
  return <View style={[styles.card, TONES[tone], style]}>{children}</View>;
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: colors.paper,
    borderRadius: radius.lg,
    borderWidth: 1.5,
    borderColor: colors.mist,
    padding: space.lg,
  },
});
