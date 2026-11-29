import { StyleSheet, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { useNetInfo } from '@react-native-community/netinfo';
import { colors, fonts, space } from '@/theme';

/** A red strip across the top whenever the phone has no connection, so failures are never a mystery. */
export function OfflineBar() {
  const net = useNetInfo();
  // isConnected is null while NetInfo is still checking; only warn when we know.
  if (net.isConnected !== false) return null;
  return (
    <View style={styles.bar} accessibilityRole="alert" accessibilityLiveRegion="assertive">
      <Ionicons name="cloud-offline" size={22} color={colors.paper} />
      <Text style={styles.text}>No internet. Payments can't be saved until you are back online.</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  bar: {
    backgroundColor: colors.kola,
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.sm,
    paddingHorizontal: space.lg,
    paddingVertical: space.sm,
  },
  text: { color: colors.paper, fontFamily: fonts.semibold, fontSize: 16, flex: 1 },
});
