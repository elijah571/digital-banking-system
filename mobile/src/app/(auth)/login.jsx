import { useEffect, useState } from 'react';
import { Linking, View } from 'react-native';
import { router, useLocalSearchParams } from 'expo-router';
import { ArrowRight } from 'lucide-react-native';
import { useDispatch } from 'react-redux';
import { CODE_URL, DEMO } from '../../config';
import { signIn } from '../../session';
import { useResendVerificationMutation } from '../../store/api';
import { signedIn } from '../../store/auth';
import { c } from '../../theme';
import { AuthPage } from '../../ui/auth';
import { Button, Field, LinkText, Notice, T } from '../../ui/kit';

export default function Login() {
  const dispatch = useDispatch();
  const { email: newEmail, confirmed } = useLocalSearchParams();
  const [email, setEmail] = useState(newEmail || '');
  const [password, setPassword] = useState('');
  // This screen is already open under the sign-up screen, so the email arrives later.
  useEffect(() => { if (newEmail) setEmail(newEmail); }, [newEmail]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [resend] = useResendVerificationMutation();

  const submit = async () => {
    if (busy) return;
    if (!email.trim() || !password) {
      setError('Enter your email and your password.');
      return;
    }
    setBusy(true);
    setError('');
    try {
      const session = await signIn(email.trim(), password);
      dispatch(signedIn(session.accessToken));
    } catch (failure) {
      setBusy(false);
      // The password was right, but the email is not confirmed yet: send a code and ask for it.
      if (failure.message.startsWith('Email not verified')) {
        resend({ email: email.trim() });
        router.push({ pathname: '/verify-email', params: { email: email.trim() } });
        return;
      }
      setError(failure.message);
    }
  };

  return (
    <AuthPage eyebrow="WELCOME BACK" title="Sign in to Eli‑Pay" description="Your money is right where you left it.">
      <Field label="Email address" required value={email} onChangeText={setEmail} placeholder="you@example.com" editable={!busy}
        keyboardType="email-address" autoCapitalize="none" autoCorrect={false} autoComplete="email" textContentType="username" />
      <Field label="Password" required value={password} onChangeText={setPassword} placeholder="Enter your password" editable={!busy}
        secureTextEntry autoCapitalize="none" autoComplete="current-password" textContentType="password" returnKeyType="go" onSubmitEditing={submit} />
      {!DEMO && <LinkText title="Forgot password?" size={12} style={{ alignSelf: 'flex-end' }} onPress={() => router.push('/forgot-password')} />}
      <Notice>{error}</Notice>
      {confirmed && !error && <Notice kind="success">Your email is confirmed. Sign in with your password.</Notice>}
      <Button title="Sign in" after={ArrowRight} onPress={submit} loading={busy} loadingText="Please wait…" />
      <View style={{ flexDirection: 'row', justifyContent: 'center', gap: 5, marginTop: 10 }}>
        <T color={c.slate[500]}>New to Eli?</T>
        <LinkText title="Create an account" onPress={() => router.push('/register')} />
      </View>
      {DEMO && <LinkText title="Just visiting? See the demo logins" size={12} style={{ alignSelf: 'center' }} onPress={() => Linking.openURL(`${CODE_URL}#live-demo`)} />}
    </AuthPage>
  );
}
