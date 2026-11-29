import { useEffect } from 'react';
import { BackHandler, ScrollView, StyleSheet, Text, View } from 'react-native';
import { Redirect, router } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import Animated, { FadeInDown } from 'react-native-reanimated';
import { getLastReceipt } from '@/services/receiptStore';
import { firstName, ghs, timeOf } from '@/services/format';
import { Screen } from '@/components/Screen';
import { Button, SuccessCheck } from '@/components/ui';
import { colors, fonts, radius, space, type } from '@/theme';

function goToTraders() {
  if (router.canDismiss()) router.dismissAll();
  else router.replace('/');
}

export default function Receipt() {
  const r = getLastReceipt();

  // Android back goes to the list, never back into a "Record payment" form for the same payment.
  useEffect(() => {
    const sub = BackHandler.addEventListener('hardwareBackPress', () => {
      goToTraders();
      return true;
    });
    return () => sub.remove();
  }, []);

  if (!r) return <Redirect href="/" />;

  const c = r.contribution;
  const first = firstName(c.traderName);
  const momo = c.method === 'MOMO';

  return (
    <Screen>
      <ScrollView contentContainerStyle={styles.body}>
        <View style={{ alignItems: 'center' }}>
          <SuccessCheck />
          <Text style={[type.title, styles.center]} accessibilityRole="header" accessibilityLiveRegion="polite">
            Saved for {first}
          </Text>
          <Text style={styles.amount}>{ghs(c.amount)}</Text>
          <View style={styles.methodRow}>
            <Ionicons name={momo ? 'phone-portrait-outline' : 'cash-outline'} size={20} color={colors.muted} />
            <Text style={type.small}>
              {momo ? 'MoMo' : 'Cash'} · {timeOf(c.recordedAt)} · {c.traderName}
            </Text>
          </View>
        </View>

        <Animated.View entering={FadeInDown.delay(250).duration(300)} style={styles.codeBox} accessible accessibilityLabel={`Receipt code ${c.receiptCode.split('').join(' ')}`}>
          <Text style={styles.codeLabel}>RECEIPT CODE</Text>
          <Text style={styles.code} selectable>
            {c.receiptCode}
          </Text>
          <Text style={[type.small, { color: '#C7CDE6', textAlign: 'center' }]}>She can check it on *384*7788#</Text>
        </Animated.View>

        <Animated.View entering={FadeInDown.delay(350).duration(300)} style={styles.cycle}>
          <View style={{ flex: 1.8 }}>
            <Text style={type.label}>This cycle</Text>
            <Text style={styles.cycleBig} numberOfLines={1} adjustsFontSizeToFit>
              {ghs(r.cycle.totalSaved)}
            </Text>
          </View>
          <View style={{ flex: 1 }}>
            <Text style={type.label}>Days saved</Text>
            <Text style={styles.cycleBig}>{r.cycle.daysSaved}</Text>
          </View>
          <View style={{ flex: 1 }}>
            <Text style={type.label}>Days left</Text>
            <Text style={styles.cycleBig}>{r.cycle.daysLeft}</Text>
          </View>
        </Animated.View>

        {r.smsPreview ? (
          <Animated.View entering={FadeInDown.delay(450).duration(300)} style={{ gap: space.sm }}>
            <View style={styles.smsHead}>
              <Ionicons name="chatbubble-ellipses" size={20} color={colors.baobab} />
              <Text style={[type.label, { color: colors.baobab }]}>SMS sent to {first}</Text>
            </View>
            <View style={styles.bubble}>
              <Text style={styles.smsText}>{r.smsPreview}</Text>
            </View>
          </Animated.View>
        ) : null}

        <Button title="Next trader" onPress={goToTraders} icon={<Ionicons name="people" size={24} color={colors.paper} />} />
        <Button
          title={`See ${first}'s savings`}
          variant="outline"
          size="secondary"
          onPress={() => router.replace({ pathname: '/trader/[id]', params: { id: String(c.traderId) } })}
        />
      </ScrollView>
    </Screen>
  );
}

const styles = StyleSheet.create({
  body: { padding: space.lg, gap: space.lg, paddingBottom: space.xxxl },
  center: { textAlign: 'center' },
  amount: { fontFamily: fonts.heavy, fontSize: 48, lineHeight: 54, color: colors.baobab, marginTop: space.xs },
  methodRow: { flexDirection: 'row', alignItems: 'center', gap: 6 },
  codeBox: { backgroundColor: colors.indigo, borderRadius: radius.xl, padding: space.xl, alignItems: 'center', gap: space.xs },
  codeLabel: { fontFamily: fonts.bold, fontSize: 13, letterSpacing: 1.5, color: colors.millet },
  code: { fontFamily: fonts.heavy, fontSize: 46, letterSpacing: 6, color: colors.paper },
  cycle: {
    flexDirection: 'row',
    gap: space.md,
    borderWidth: 1.5,
    borderColor: colors.mist,
    borderRadius: radius.lg,
    padding: space.lg,
  },
  cycleBig: { fontFamily: fonts.bold, fontSize: 22, color: colors.ink },
  smsHead: { flexDirection: 'row', alignItems: 'center', gap: 6 },
  bubble: {
    backgroundColor: colors.mistSoft,
    borderRadius: radius.lg,
    borderTopLeftRadius: 4,
    padding: space.lg,
    borderWidth: 1,
    borderColor: colors.mist,
  },
  smsText: { fontFamily: fonts.regular, fontSize: 17, lineHeight: 24, color: colors.ink },
});
