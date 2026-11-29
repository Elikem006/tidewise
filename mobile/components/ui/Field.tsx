import { forwardRef } from 'react';
import { StyleSheet, Text, TextInput, TextInputProps, View } from 'react-native';
import { colors, fonts, radius, space, touch, type } from '@/theme';

interface Props extends TextInputProps {
  label: string;
  error?: string | null;
  hint?: string;
  big?: boolean;
}

export const Field = forwardRef<TextInput, Props>(function Field({ label, error, hint, big, style, ...rest }, ref) {
  return (
    <View style={{ gap: space.xs }}>
      <Text style={type.label}>{label}</Text>
      <TextInput
        ref={ref}
        placeholderTextColor={colors.muted}
        accessibilityLabel={label}
        style={[styles.input, big && styles.big, error ? { borderColor: colors.kola } : null, style]}
        {...rest}
      />
      {error ? (
        <Text style={[type.small, { color: colors.kola }]} accessibilityLiveRegion="polite">
          {error}
        </Text>
      ) : hint ? (
        <Text style={type.small}>{hint}</Text>
      ) : null}
    </View>
  );
});

const styles = StyleSheet.create({
  input: {
    minHeight: touch.main,
    borderWidth: 2,
    borderColor: colors.border,
    borderRadius: radius.md,
    paddingHorizontal: space.lg,
    fontFamily: fonts.semibold,
    fontSize: 20,
    color: colors.ink,
    backgroundColor: colors.paper,
  },
  big: {
    minHeight: 80,
    fontFamily: fonts.heavy,
    fontSize: 40,
  },
});
