import { ReactNode } from 'react';
import { ActivityIndicator, Pressable, StyleProp, StyleSheet, Text, View, ViewStyle } from 'react-native';
import Animated, { useAnimatedStyle, useSharedValue, withTiming } from 'react-native-reanimated';
import * as Haptics from 'expo-haptics';
import { colors, duration, pressScale, radius, space, touch, type } from '@/theme';

export type ButtonVariant = 'primary' | 'gold' | 'success' | 'outline' | 'ghost' | 'danger';

interface Props {
  title: string;
  onPress: () => void;
  variant?: ButtonVariant;
  /** "main" is the 60dp action button; "secondary" is 52dp. */
  size?: 'main' | 'secondary';
  loading?: boolean;
  disabled?: boolean;
  icon?: ReactNode;
  subtitle?: string;
  style?: StyleProp<ViewStyle>;
  accessibilityHint?: string;
}

const AnimatedPressable = Animated.createAnimatedComponent(Pressable);

const VARIANTS: Record<ButtonVariant, { bg: string; fg: string; border: string }> = {
  primary: { bg: colors.indigo, fg: colors.paper, border: colors.indigo },
  gold: { bg: colors.millet, fg: colors.ink, border: colors.millet },
  success: { bg: colors.baobab, fg: colors.paper, border: colors.baobab },
  outline: { bg: colors.paper, fg: colors.indigo, border: colors.indigo },
  ghost: { bg: 'transparent', fg: colors.indigo, border: 'transparent' },
  danger: { bg: colors.paper, fg: colors.kola, border: colors.kola },
};

/** Press-scale and a haptic tap (carried over from Tally), sized for one-handed use in the market. */
export function Button({
  title,
  onPress,
  variant = 'primary',
  size = 'main',
  loading,
  disabled,
  icon,
  subtitle,
  style,
  accessibilityHint,
}: Props) {
  const scale = useSharedValue(1);
  const anim = useAnimatedStyle(() => ({ transform: [{ scale: scale.value }] }));
  const off = !!(disabled || loading);
  const v = VARIANTS[variant];

  return (
    <AnimatedPressable
      accessibilityRole="button"
      accessibilityLabel={subtitle ? `${title}. ${subtitle}` : title}
      accessibilityHint={accessibilityHint}
      accessibilityState={{ disabled: off, busy: !!loading }}
      disabled={off}
      onPressIn={() => {
        scale.value = withTiming(pressScale, { duration: duration.fast });
      }}
      onPressOut={() => {
        scale.value = withTiming(1, { duration: duration.fast });
      }}
      onPress={() => {
        Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Medium).catch(() => {});
        onPress();
      }}
      style={[
        styles.base,
        {
          minHeight: size === 'main' ? touch.main : touch.secondary,
          backgroundColor: v.bg,
          borderColor: v.border,
          opacity: disabled && !loading ? 0.45 : 1,
        },
        anim,
        style,
      ]}
    >
      {loading ? (
        <ActivityIndicator color={v.fg} size="large" />
      ) : (
        <View style={styles.row}>
          {icon}
          <View style={{ alignItems: 'center', flexShrink: 1 }}>
            <Text style={[type.button, { color: v.fg, fontSize: size === 'main' ? 20 : 18 }]} numberOfLines={2}>
              {title}
            </Text>
            {subtitle ? (
              <Text style={[type.small, { color: v.fg, opacity: 0.9 }]} numberOfLines={1}>
                {subtitle}
              </Text>
            ) : null}
          </View>
        </View>
      )}
    </AnimatedPressable>
  );
}

const styles = StyleSheet.create({
  base: {
    borderRadius: radius.lg,
    borderWidth: 2,
    paddingHorizontal: space.xl,
    paddingVertical: space.sm,
    alignItems: 'center',
    justifyContent: 'center',
  },
  row: { flexDirection: 'row', alignItems: 'center', gap: space.sm },
});
