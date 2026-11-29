import { useEffect, useState } from 'react';
import { StyleSheet, Text } from 'react-native';
import Animated, { FadeInDown, FadeOutDown } from 'react-native-reanimated';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { Ionicons } from '@expo/vector-icons';
import { colors, fonts, radius, space } from '@/theme';

// A tiny global toast: call showToast() from anywhere, <ToastHost/> lives in the root layout.

type ToastMsg = { id: number; text: string; tone: 'success' | 'info' };
let listener: ((t: ToastMsg) => void) | null = null;
let seq = 0;

export function showToast(text: string, tone: 'success' | 'info' = 'success') {
  listener?.({ id: ++seq, text, tone });
}

export function ToastHost() {
  const [msg, setMsg] = useState<ToastMsg | null>(null);
  const insets = useSafeAreaInsets();

  useEffect(() => {
    listener = setMsg;
    return () => {
      listener = null;
    };
  }, []);

  useEffect(() => {
    if (!msg) return;
    const t = setTimeout(() => setMsg(null), 3200);
    return () => clearTimeout(t);
  }, [msg]);

  if (!msg) return null;
  return (
    <Animated.View
      key={msg.id}
      entering={FadeInDown.duration(220)}
      exiting={FadeOutDown.duration(180)}
      pointerEvents="none"
      style={[styles.toast, { bottom: insets.bottom + space.xl, backgroundColor: msg.tone === 'success' ? colors.baobab : colors.indigo }]}
      accessibilityLiveRegion="polite"
    >
      <Ionicons name={msg.tone === 'success' ? 'checkmark-circle' : 'information-circle'} size={24} color={colors.paper} />
      <Text style={styles.text}>{msg.text}</Text>
    </Animated.View>
  );
}

const styles = StyleSheet.create({
  toast: {
    position: 'absolute',
    left: space.lg,
    right: space.lg,
    borderRadius: radius.lg,
    paddingHorizontal: space.lg,
    paddingVertical: space.md,
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.sm,
    elevation: 6,
    shadowColor: '#000',
    shadowOpacity: 0.2,
    shadowRadius: 8,
    shadowOffset: { width: 0, height: 3 },
  },
  text: { color: colors.paper, fontFamily: fonts.semibold, fontSize: 17, flex: 1 },
});
