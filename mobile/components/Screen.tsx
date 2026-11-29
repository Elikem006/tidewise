import { ReactNode } from 'react';
import { View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { colors } from '@/theme';
import { OfflineBar } from './OfflineBar';

/** Every screen: safe areas, white background, and the offline strip on top. */
export function Screen({ children, bottom = true }: { children: ReactNode; bottom?: boolean }) {
  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: colors.paper }} edges={bottom ? ['top', 'bottom'] : ['top']}>
      <OfflineBar />
      <View style={{ flex: 1 }}>{children}</View>
    </SafeAreaView>
  );
}
