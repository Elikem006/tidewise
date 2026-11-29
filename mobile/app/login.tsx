import { useRef, useState } from 'react';
import { KeyboardAvoidingView, Platform, Pressable, ScrollView, StyleSheet, Text, TextInput, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { api, ApiError, API_URL } from '@/services/api';
import { saveSession, takeExpiredNotice } from '@/services/session';
import { Screen } from '@/components/Screen';
import { Banner, BrandMark, Button, Card, Field } from '@/components/ui';
import { colors, fonts, space, type } from '@/theme';

const SAMPLE_PHONE = '0244000001';
const SAMPLE_PASSWORD = 'tidewise123';

export default function Login() {
  const [phone, setPhone] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [expired] = useState(() => takeExpiredNotice());
  const passwordRef = useRef<TextInput>(null);

  async function logIn(p = phone, pw = password) {
    if (!p.trim() || !pw) {
      setError('Type your phone number and password.');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const res = await api.login(p.trim(), pw);
      await saveSession({ token: res.token, collector: res.collector });
      // The layout guard switches to the Today screen by itself.
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not log in. Please try again.');
      setBusy(false);
    }
  }

  return (
    <Screen>
      <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView contentContainerStyle={styles.body} keyboardShouldPersistTaps="handled">
          <View style={styles.brand}>
            <BrandMark size={56} />
            <View>
              <Text style={styles.wordmark}>TideWise</Text>
              <Text style={type.label}>Susu collector app</Text>
            </View>
          </View>

          <Text style={type.title} accessibilityRole="header">
            Log in
          </Text>

          {expired ? <Banner tone="warning" message="You were logged out. Please log in again." /> : null}
          {error ? <Banner tone="error" message={error} /> : null}

          <Field
            label="Phone number"
            value={phone}
            onChangeText={setPhone}
            keyboardType="phone-pad"
            autoComplete="tel"
            textContentType="telephoneNumber"
            placeholder="024 400 0001"
            returnKeyType="next"
            onSubmitEditing={() => passwordRef.current?.focus()}
            editable={!busy}
          />
          <View>
            <Field
              ref={passwordRef}
              label="Password"
              value={password}
              onChangeText={setPassword}
              secureTextEntry={!showPassword}
              autoCapitalize="none"
              autoCorrect={false}
              returnKeyType="go"
              onSubmitEditing={() => logIn()}
              editable={!busy}
              style={{ paddingRight: 64 }}
            />
            <Pressable
              accessibilityRole="button"
              accessibilityLabel={showPassword ? 'Hide password' : 'Show password'}
              onPress={() => setShowPassword((s) => !s)}
              style={styles.eye}
            >
              <Ionicons name={showPassword ? 'eye-off' : 'eye'} size={26} color={colors.muted} />
            </Pressable>
          </View>

          <Button title="Log in" onPress={() => logIn()} loading={busy} />

          <Card tone="gold" style={{ gap: space.sm }}>
            <Text style={type.bodyStrong}>Demo login (sample data)</Text>
            <Text style={type.body}>
              Phone <Text style={styles.mono}>{SAMPLE_PHONE}</Text>
              {'\n'}Password <Text style={styles.mono}>{SAMPLE_PASSWORD}</Text>
            </Text>
            <Button
              title="Use demo login"
              variant="outline"
              size="secondary"
              disabled={busy}
              onPress={() => {
                setPhone(SAMPLE_PHONE);
                setPassword(SAMPLE_PASSWORD);
                logIn(SAMPLE_PHONE, SAMPLE_PASSWORD);
              }}
            />
          </Card>

          <Text style={[type.small, { textAlign: 'center' }]}>
            Prototype with sample data{'\n'}Server: {API_URL || 'not set'}
          </Text>
        </ScrollView>
      </KeyboardAvoidingView>
    </Screen>
  );
}

const styles = StyleSheet.create({
  body: { padding: space.xl, gap: space.lg, paddingBottom: space.xxxl },
  brand: { flexDirection: 'row', alignItems: 'center', gap: space.md, marginTop: space.lg, marginBottom: space.sm },
  wordmark: { fontFamily: fonts.heavy, fontSize: 34, color: colors.indigo, lineHeight: 38 },
  mono: { fontFamily: fonts.bold, color: colors.ink },
  eye: { position: 'absolute', right: 4, bottom: 4, width: 56, height: 56, alignItems: 'center', justifyContent: 'center' },
});
