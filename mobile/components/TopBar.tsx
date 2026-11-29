import { ReactNode } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { router } from 'expo-router';
import { colors, space, touch, type } from '@/theme';

/** Back arrow + title. The back target is a full 56dp square. */
export function TopBar({ title, right, onBack }: { title: string; right?: ReactNode; onBack?: () => void }) {
  return (
    <View style={styles.bar}>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="Back"
        hitSlop={8}
        onPress={() => {
          if (onBack) return onBack();
          if (router.canGoBack()) router.back();
          else router.replace('/');
        }}
        style={({ pressed }) => [styles.back, pressed && { backgroundColor: colors.mist }]}
      >
        <Ionicons name="arrow-back" size={30} color={colors.indigo} />
      </Pressable>
      <Text style={[type.heading, { flex: 1 }]} numberOfLines={1} accessibilityRole="header">
        {title}
      </Text>
      {right}
    </View>
  );
}

const styles = StyleSheet.create({
  bar: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.sm,
    paddingHorizontal: space.sm,
    paddingVertical: space.xs,
    borderBottomWidth: 1,
    borderBottomColor: colors.mist,
    backgroundColor: colors.paper,
  },
  back: {
    width: touch.main - 4,
    height: touch.main - 4,
    borderRadius: 999,
    alignItems: 'center',
    justifyContent: 'center',
  },
});
