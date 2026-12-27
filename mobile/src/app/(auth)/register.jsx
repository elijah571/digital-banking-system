import { useState } from 'react';
import { router } from 'expo-router';
import { ArrowRight } from 'lucide-react-native';
import { errorText, useRegisterMutation, useResendVerificationMutation } from '../../store/api';
import { AuthPage, Done } from '../../ui/auth';
import { Button, Field, LinkText, Notice } from '../../ui/kit';
import { useShell } from '../../ui/shell';

export default function Register() {
  const { notify } = useShell();
  const [form, setForm] = useState({ fullName: '', email: '', password: '', again: '' });
  const [error, setError] = useState('');
  const [sent, setSent] = useState(false);
  const [register, { isLoading }] = useRegisterMutation();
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

  if (sent) {
    return (
      <Done title="Check your inbox" onBack={() => router.back()} extra={<LinkText title="Resend verification email" disabled={resendState.isLoading} onPress={sendAgain} style={{ marginTop: 18 }} />}>
        We sent a verification link to {email}. Please verify your email before signing in.
      </Done>
    );
  }
  return (
    <AuthPage eyebrow="GET STARTED" title="Create your account" description="A better banking experience starts here.">
      <Field label="Full name" required value={form.fullName} onChangeText={set('fullName')} placeholder="Your legal full name" autoComplete="name" />
      <Field label="Email address" required value={form.email} onChangeText={set('email')} placeholder="you@example.com" keyboardType="email-address" autoCapitalize="none" autoCorrect={false} autoComplete="email" />
      <Field label="Password" required value={form.password} onChangeText={set('password')} placeholder="At least 8 characters" secureTextEntry autoCapitalize="none" autoComplete="new-password" />
      <Field label="Confirm password" required value={form.again} onChangeText={set('again')} placeholder="Re-enter your password" secureTextEntry autoCapitalize="none" autoComplete="new-password" />
      <Notice>{error}</Notice>
      <Button title="Create account" after={ArrowRight} loading={isLoading} loadingText="Please wait…" onPress={submit} />
      <LinkText title="Already banking with us? Sign in" onPress={() => router.back()} style={{ alignSelf: 'center' }} />
    </AuthPage>
  );
}
