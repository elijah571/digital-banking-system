import { useState } from 'react';
import { router } from 'expo-router';
import { ArrowRight } from 'lucide-react-native';
import { errorText, useForgotPasswordMutation } from '../../store/api';
import { AuthPage, Done } from '../../ui/auth';
import { Button, Field, LinkText, Notice } from '../../ui/kit';

export default function ForgotPassword() {
  const [email, setEmail] = useState('');
  const [error, setError] = useState('');
  const [sent, setSent] = useState(false);
  const [forgot, { isLoading }] = useForgotPasswordMutation();

  const submit = async () => {
    setError('');
    try {
      await forgot({ email: email.trim() }).unwrap();
      setSent(true);
    } catch (failure) {
      setError(errorText(failure, 'We could not send the email.'));
    }
  };

  if (sent) {
    return (
      <Done title="Check your email" onBack={() => router.back()}>
        If an account exists for that address, we sent a link to choose a new password. Open it in your browser, then sign in here.
      </Done>
    );
  }
  return (
    <AuthPage eyebrow="ACCOUNT RECOVERY" title="Reset your password" description="We’ll email you a secure link to recover your account.">
      <Field label="Email address" required value={email} onChangeText={setEmail} placeholder="you@example.com" keyboardType="email-address" autoCapitalize="none" autoCorrect={false} autoComplete="email" />
      <Notice>{error}</Notice>
      <Button title="Send reset link" after={ArrowRight} disabled={!email.trim()} loading={isLoading} loadingText="Please wait…" onPress={submit} />
      <LinkText title="Remember your password? Sign in" onPress={() => router.back()} style={{ alignSelf: 'center' }} />
    </AuthPage>
  );
}
