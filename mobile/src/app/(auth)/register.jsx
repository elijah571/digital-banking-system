import { useState } from 'react';
import { View } from 'react-native';
import { router } from 'expo-router';
import { ArrowRight } from 'lucide-react-native';
import { getRandomBytes } from 'expo-crypto';
import { DEMO } from '../../config';
import { errorText, useConfirmEmailMutation, useRegisterMutation, useResendVerificationMutation } from '../../store/api';
import { DemoInbox } from '../../ui/bank';
import { AuthPage, Done } from '../../ui/auth';
import { Button, Field, LinkText, Notice } from '../../ui/kit';
import { useShell } from '../../ui/shell';

// Long and random, because whoever knows this email can read its inbox.
const visitorEmail = () => `visitor-${Array.from(getRandomBytes(12), (byte) => 'abcdefghijklmnopqrstuvwxyz012345'[byte % 32]).join('')}@visitor.elipay.example`;

export default function Register() {
  const { notify } = useShell();
  const [form, setForm] = useState(() => ({ fullName: '', email: DEMO ? visitorEmail() : '', password: '', again: '' }));
  const [error, setError] = useState('');
  const [sent, setSent] = useState(false);
  const [register, { isLoading }] = useRegisterMutation();
  const [confirmEmail, confirmState] = useConfirmEmailMutation();
  const [resend, resendState] = useResendVerificationMutation();
  const set = (key) => (value) => setForm((old) => ({ ...old, [key]: value }));
  const email = form.email.trim();

  const submit = async () => {
    if (!form.fullName.trim() || !email) return setError('Enter your name and your email.');
    if (form.password.length < 8) return setError('Choose a password with at least 8 characters.');
    if (form.password !== form.again) return setError('The passwords do not match.');
    setError('');
    try {
      await register({ fullName: form.fullName.trim(), email, password: form.password }).unwrap();
      setSent(true);
    } catch (failure) {
      setError(errorText(failure, 'We could not create your account.'));
    }
  };

  const sendAgain = async () => {
    try {
      await resend({ email }).unwrap();
      notify('A new verification email has been sent.', 'success');
    } catch (failure) {
      notify(errorText(failure, 'Could not resend the verification email.'), 'error');
    }
  };

  const confirm = async (token) => {
    try {
      await confirmEmail(token).unwrap();
      router.dismissTo({ pathname: '/login', params: { email } });
    } catch {
      notify('This link did not work. Ask for a new email and try again.', 'error');
    }
  };

  if (sent) {
    return (
      <Done title="Check your inbox" onBack={() => router.back()} extra={
        <>
          {DEMO && <View style={{ alignSelf: 'stretch' }}><DemoInbox email={email} onConfirm={confirm} confirming={confirmState.isLoading} /></View>}
          <LinkText title="Resend verification email" disabled={resendState.isLoading} onPress={sendAgain} style={{ marginTop: 18 }} />
        </>
      }>
        We sent a verification link to {email}. Please verify your email before signing in.
      </Done>
    );
  }
  return (
    <AuthPage eyebrow="GET STARTED" title="Create your account" description="A better banking experience starts here.">
      <Field label="Full name" required value={form.fullName} onChangeText={set('fullName')} placeholder={DEMO ? 'A made-up name' : 'Your legal full name'} maxLength={100} autoComplete={DEMO ? 'off' : 'name'} />
      <Field label="Email address" required readOnly={DEMO} hint={DEMO ? 'We made this email for you. Write it down if you want to sign in again later.' : undefined} value={form.email} onChangeText={set('email')} placeholder="you@example.com" keyboardType="email-address" autoCapitalize="none" autoCorrect={false} autoComplete="email" />
      <Field label="Password" required hint={DEMO ? 'Use a new password, not one of your real ones.' : undefined} value={form.password} onChangeText={set('password')} placeholder="At least 8 characters" secureTextEntry autoCapitalize="none" autoComplete="new-password" />
      <Field label="Confirm password" required value={form.again} onChangeText={set('again')} placeholder="Re-enter your password" secureTextEntry autoCapitalize="none" autoComplete="new-password" />
      <Notice>{error}</Notice>
      <Button title="Create account" after={ArrowRight} loading={isLoading} loadingText="Please wait…" onPress={submit} />
      <LinkText title="Already banking with us? Sign in" onPress={() => router.back()} style={{ alignSelf: 'center' }} />
    </AuthPage>
  );
}
