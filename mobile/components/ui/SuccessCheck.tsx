import { useEffect } from 'react';
import { StyleSheet, View } from 'react-native';
import Animated, {
  type SharedValue,
  useAnimatedProps,
  useAnimatedStyle,
  useSharedValue,
  withDelay,
  withSpring,
  withTiming,
} from 'react-native-reanimated';
import Svg, { Circle, Path } from 'react-native-svg';
import { colors } from '@/theme';

// Adapted from Tally's SuccessBurst: a ring closes, a check draws, and the rays fan out once.
// It plays on its own, with no OK button, so the busiest action in the app doesn't need an extra tap.

const AnimatedCircle = Animated.createAnimatedComponent(Circle);
const AnimatedPath = Animated.createAnimatedComponent(Path);

const SIZE = 132;
const R = 54;
const C = 2 * Math.PI * R;
const CHECK_LEN = 64;
const RAYS = [0, 45, 90, 135, 180, 225, 270, 315];

function Ray({ angle, progress, color }: { angle: number; progress: SharedValue<number>; color: string }) {
  const style = useAnimatedStyle(() => {
    const p = progress.value;
    const dist = 58 + p * 22;
    const rad = (angle * Math.PI) / 180;
    return {
      opacity: p < 0.15 ? p / 0.15 : Math.max(0, 1 - (p - 0.15) / 0.85),
      transform: [{ translateX: Math.cos(rad) * dist }, { translateY: Math.sin(rad) * dist }, { scale: 0.4 + p * 0.6 }],
    };
  });
  return <Animated.View style={[styles.ray, { backgroundColor: color }, style]} />;
}

export function SuccessCheck({ color = colors.baobab }: { color?: string }) {
  const ring = useSharedValue(0);
  const check = useSharedValue(0);
  const rays = useSharedValue(0);
  const pop = useSharedValue(0.8);

  useEffect(() => {
    pop.value = withSpring(1, { damping: 12, stiffness: 180 });
    ring.value = withTiming(1, { duration: 420 });
    check.value = withDelay(300, withTiming(1, { duration: 300 }));
    rays.value = withDelay(420, withTiming(1, { duration: 600 }));
  }, [pop, ring, check, rays]);

  const ringProps = useAnimatedProps(() => ({ strokeDashoffset: C * (1 - ring.value) }));
  const checkProps = useAnimatedProps(() => ({ strokeDashoffset: CHECK_LEN * (1 - check.value) }));
  const shell = useAnimatedStyle(() => ({ transform: [{ scale: pop.value }] }));

  return (
    <View style={styles.wrap} accessibilityElementsHidden importantForAccessibility="no-hide-descendants">
      {RAYS.map((a) => (
        <Ray key={a} angle={a} progress={rays} color={colors.millet} />
      ))}
      <Animated.View style={shell}>
        <Svg width={SIZE} height={SIZE} viewBox={`0 0 ${SIZE} ${SIZE}`}>
          <Circle cx={SIZE / 2} cy={SIZE / 2} r={R} fill={colors.baobabSoft} />
          <AnimatedCircle
            cx={SIZE / 2}
            cy={SIZE / 2}
            r={R}
            stroke={color}
            strokeWidth={8}
            fill="none"
            strokeDasharray={C}
            strokeLinecap="round"
            animatedProps={ringProps}
            transform={`rotate(-90 ${SIZE / 2} ${SIZE / 2})`}
          />
          <AnimatedPath
            d="M42 68 L59 85 L92 50"
            stroke={color}
            strokeWidth={10}
            fill="none"
            strokeLinecap="round"
            strokeLinejoin="round"
            strokeDasharray={CHECK_LEN}
            animatedProps={checkProps}
          />
        </Svg>
      </Animated.View>
    </View>
  );
}

const styles = StyleSheet.create({
  wrap: { width: 180, height: 180, alignItems: 'center', justifyContent: 'center' },
  ray: { position: 'absolute', width: 10, height: 10, borderRadius: 5 },
});
