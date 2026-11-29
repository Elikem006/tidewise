import { useRef, useState } from 'react';
import { KeyboardAvoidingView, Platform, Pressable, ScrollView, StyleSheet, Text, TextInput, View } from 'react-native';
import { router } from 'expo-router';
import { api, ApiError } from '@/services/api';
import { amount2, firstName, ghs, parseAmount } from '@/services/format';
import { Screen } from '@/components/Screen';
import { TopBar } from '@/components/TopBar';
import { showToast } from '@/components/Toast';
import { Banner, Button, Field } from '@/components/ui';
import { colors, fonts, radius, space, touch, type } from '@/theme';

const GOODS = ['Yam', 'Maize', 'Onions', 'Shea butter', 'Groundnuts', 'Rice', 'Pepper', 'Tomatoes'];
const DAILY = [5, 10, 20, 50];

export default function AddTrader() {
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [goods, setGoods] = useState('');
  const [daily, setDaily] = useState('10.00');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [phoneError, setPhoneError] = useState<string | null>(null);
  const [nameError, setNameError] = useState<string | null>(null);
  const phoneRef = useRef<TextInput>(null);

  const dailyNum = parseAmount(daily);
  const dailyError = !Number.isFinite(dailyNum) || dailyNum <= 0 ? 'Daily amount must be more than GHS 0' : dailyNum > 5000 ? 'That looks too high (max GHS 5,000)' : null;

  async function save() {
    setError(null);
    const nErr = name.trim() ? null : 'Type her name';
    const digits = phone.replace(/\D/g, '');
    const pErr = digits.length < 9 ? 'Type her phone number, e.g. 024 100 0199' : null;
    setNameError(nErr);
    setPhoneError(pErr);
    if (nErr || pErr || dailyError) return;

    setBusy(true);
    try {
      const d = await api.addTrader({
        name: name.trim(),
        phone: phone.trim(),
        goods: goods.trim() || undefined,
        dailyAmount: dailyNum,
      });
      showToast(`${firstName(d.summary.name)} added. Welcome SMS sent.`);
      router.replace({ pathname: '/record/[id]', params: { id: String(d.summary.id), name: d.summary.name } });
    } catch (e) {
      if (e instanceof ApiError && e.code === 'PHONE_TAKEN') {
        setPhoneError(e.message);
      } else if (!(e instanceof ApiError && e.kind === 'auth')) {
        setError(e instanceof ApiError ? e.message : 'Could not add this trader. Please try again.');
      }
      setBusy(false);
    }
  }

  return (
    <Screen>
      <TopBar title="Add trader" />
      <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView contentContainerStyle={styles.body} keyboardShouldPersistTaps="handled">
          {error ? <Banner message={error} /> : null}

          <Field
            label="Her name"
            value={name}
            onChangeText={(v) => {
              setName(v);
              setNameError(null);
            }}
            placeholder="e.g. Zenabu Fuseini"
            autoCapitalize="words"
            returnKeyType="next"
            onSubmitEditing={() => phoneRef.current?.focus()}
            error={nameError}
            editable={!busy}
          />
          <Field
            ref={phoneRef}
            label="Her phone number"
            value={phone}
            onChangeText={(v) => {
              setPhone(v);
              setPhoneError(null);
            }}
            placeholder="024 100 0199"
            keyboardType="phone-pad"
            error={phoneError}
            hint="Her SMS receipts go to this number."
            editable={!busy}
          />

          <View style={{ gap: space.sm }}>
            <Field label="What she sells" value={goods} onChangeText={setGoods} placeholder="e.g. Yam" autoCapitalize="words" editable={!busy} />
            <View style={styles.chips}>
              {GOODS.map((g) => {
                const active = goods.trim().toLowerCase() === g.toLowerCase();
                return (
                  <Pressable
                    key={g}
                    accessibilityRole="button"
                    accessibilityState={{ selected: active }}
                    onPress={() => setGoods(active ? '' : g)}
                    style={[styles.chip, active && styles.chipActive]}
                  >
                    <Text style={[styles.chipText, active && { color: colors.paper }]}>{g}</Text>
                  </Pressable>
                );
              })}
            </View>
          </View>

          <View style={{ gap: space.sm }}>
            <Field
              label="Daily amount (GHS)"
              value={daily}
              onChangeText={(v) => setDaily(v.replace(/[^0-9.]/g, ''))}
              keyboardType="decimal-pad"
              selectTextOnFocus
              error={daily.length ? dailyError : 'Type the daily amount'}
              editable={!busy}
            />
            <View style={styles.chips}>
              {DAILY.map((n) => {
                const active = Math.abs(dailyNum - n) < 0.001;
                return (
                  <Pressable
                    key={n}
                    accessibilityRole="button"
                    accessibilityLabel={ghs(n)}
                    accessibilityState={{ selected: active }}
                    onPress={() => setDaily(amount2(n))}
                    style={[styles.chip, styles.chipWide, active && styles.chipActive]}
                  >
                    <Text style={[styles.chipText, active && { color: colors.paper }]}>{n}</Text>
                  </Pressable>
                );
              })}
            </View>
          </View>

          <Button
            title="Add trader"
            subtitle={!dailyError && name.trim() ? `${name.trim()} · ${ghs(dailyNum)} a day` : undefined}
            variant="gold"
            loading={busy}
            onPress={save}
          />
          <Text style={[type.small, { textAlign: 'center' }]}>She gets a welcome SMS. Her savings cycle starts today.</Text>
        </ScrollView>
      </KeyboardAvoidingView>
    </Screen>
  );
}

const styles = StyleSheet.create({
  body: { padding: space.lg, gap: space.xl, paddingBottom: space.xxxl },
  chips: { flexDirection: 'row', flexWrap: 'wrap', gap: space.sm },
  chip: {
    minHeight: touch.min,
    paddingHorizontal: space.lg,
    borderRadius: radius.pill,
    borderWidth: 2,
    borderColor: colors.border,
    alignItems: 'center',
    justifyContent: 'center',
  },
  chipWide: { minWidth: 72 },
  chipActive: { backgroundColor: colors.indigo, borderColor: colors.indigo },
  chipText: { fontFamily: fonts.semibold, fontSize: 17, color: colors.ink },
});
