import { ReactNode } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import * as Haptics from 'expo-haptics';
import { colors, radius, space, touch, type } from '@/theme';

interface Option<T extends string> {
  value: T;
  label: string;
  icon?: (active: boolean) => ReactNode;
}

/** Big two-way toggle (Cash / MoMo). Each half is a full-height touch target. */
export function Segmented<T extends string>({
  options,
  value,
  onChange,
  label,
  disabled,
}: {
  options: Option<T>[];
  value: T;
  onChange: (v: T) => void;
  label: string;
  disabled?: boolean;
}) {
  return (
    <View accessibilityRole="radiogroup" accessibilityLabel={label} style={[styles.wrap, disabled && { opacity: 0.5 }]}>
      {options.map((o) => {
        const active = o.value === value;
        return (
          <Pressable
            key={o.value}
            disabled={disabled}
            accessibilityRole="radio"
            accessibilityState={{ checked: active, disabled }}
            accessibilityLabel={o.label}
            onPress={() => {
              if (!active) Haptics.selectionAsync().catch(() => {});
              onChange(o.value);
            }}
            style={[styles.opt, active && styles.active]}
          >
            {o.icon?.(active)}
            <Text style={[type.button, { color: active ? colors.paper : colors.indigo }]}>{o.label}</Text>
          </Pressable>
        );
      })}
    </View>
  );
}

const styles = StyleSheet.create({
  wrap: {
    flexDirection: 'row',
    borderWidth: 2,
    borderColor: colors.indigo,
    borderRadius: radius.lg,
    overflow: 'hidden',
  },
  opt: {
    flex: 1,
    minHeight: touch.main + 4,
    alignItems: 'center',
    justifyContent: 'center',
    flexDirection: 'row',
    gap: space.sm,
    backgroundColor: colors.paper,
  },
  active: { backgroundColor: colors.indigo },
});
