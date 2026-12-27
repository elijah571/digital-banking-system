import { useState } from 'react';
import { router } from 'expo-router';
import { ArrowRight } from 'lucide-react-native';
import { DEMO } from '../../config';
import { errorText, useRegisterMutation } from '../../store/api';
import { AuthPage } from '../../ui/auth';
import { Button, Field, LinkText, Notice } from '../../ui/kit';

export default function Register() {
  const [form, setForm] = useState({ fullName: '', email: '', password: '', again: '' });
  const [error, setError] = useState('');
  const [register, { isLoading }] = useRegisterMutation();
  const set = (key) => (value) => setForm((old) => ({ ...old, [key]: value }));
  const email = form.email.trim();

  const submit = async () => {
    if (!form.fullName.trim() || !email) return setError('Enter your name and your email.');
    if (form.password.length < 8) return setError('Choose a password with at least 8 characters.');
    if (form.password !== form.again) return setError('The passwords do not match.');
    setError('');
    try {
      await register({ fullName: form.fullName.trim(), email, password: form.password }).unwrap();
      router.replace({ pathname: '/verify-email', params: { email } });
    } catch (failure) {
      setError(errorText(failure, 'We could not create your account.'));
    }
  };

  return (
    <AuthPage eyebrow="GET STARTED" title="Create your account" description="A better banking experience starts here.">
      <Field label="Full name" required value={form.fullName} onChangeText={set('fullName')} hint={DEMO ? 'Other visitors can see this name, so a made-up one is fine.' : undefined} placeholder={DEMO ? 'Your name' : 'Your legal full name'} maxLength={100} autoComplete="name" />
      <Field label="Email address" required hint={DEMO ? 'Use your real email: we send a code to it. It is deleted when the demo is reset.' : undefined} value={form.email} onChangeText={set('email')} placeholder="you@example.com" keyboardType="email-address" autoCapitalize="none" autoCorrect={false} autoComplete="email" />
      <Field label="Password" required hint={DEMO ? 'Use a new password, not one of your real ones.' : undefined} value={form.password} onChangeText={set('password')} placeholder="At least 8 characters" secureTextEntry autoCapitalize="none" autoComplete="new-password" />
      <Field label="Confirm password" required value={form.again} onChangeText={set('again')} placeholder="Re-enter your password" secureTextEntry autoCapitalize="none" autoComplete="new-password" />
      <Notice>{error}</Notice>
      <Button title="Create account" after={ArrowRight} loading={isLoading} loadingText="Please wait…" onPress={submit} />
      <LinkText title="Already banking with us? Sign in" onPress={() => router.back()} style={{ alignSelf: 'center' }} />
    </AuthPage>
  );
}
