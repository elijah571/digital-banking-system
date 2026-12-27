import { useEffect, useState } from 'react';
import { router, useLocalSearchParams } from 'expo-router';
import { ArrowRight } from 'lucide-react-native';
import { errorText, useResendVerificationMutation, useVerifyEmailMutation } from '../../store/api';
import { AuthPage } from '../../ui/auth';
import { Button, Field, LinkText, Notice } from '../../ui/kit';

const WAIT_SECONDS = 30; // the same as EmailCodeService.WAIT

/** After sign-up: the person types the 6 digits from the email, or asks for a new code after 30 seconds. */
export default function VerifyEmail() {
  const { email } = useLocalSearchParams();
  const [code, setCode] = useState('');
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [canAskAt, setCanAskAt] = useState(() => Date.now() + WAIT_SECONDS * 1000);
  const [seconds, setSeconds] = useState(WAIT_SECONDS);
  const [verifyEmail, { isLoading }] = useVerifyEmailMutation();
  const [resend, { isLoading: isSending }] = useResendVerificationMutation();

  // It looks at the clock, because the timers of a phone stop while the person reads the email in another app.
  useEffect(() => {
    const tick = () => setSeconds(Math.max(0, Math.ceil((canAskAt - Date.now()) / 1000)));
    tick();
    const timer = setInterval(tick, 500);
    return () => clearInterval(timer);
  }, [canAskAt]);

  const confirm = async () => {
    if (code.length !== 6 || isLoading) return;
    setError('');
    setNotice('');
    try {
      await verifyEmail({ email, code }).unwrap();
      router.dismissTo({ pathname: '/login', params: { email, confirmed: 'yes' } });
    } catch (failure) {
      setCode('');
      setError(errorText(failure, 'We could not check the code. Please try again.'));
    }
  };

  const askAgain = async () => {
    setError('');
    setNotice('');
    try {
      const answer = await resend({ email }).unwrap();
      setCode('');
      setNotice(answer?.message || 'A new code is on its way.');
      setCanAskAt(Date.now() + WAIT_SECONDS * 1000);
    } catch (failure) {
      setError(errorText(failure, 'Could not send a new code. Please try again.'));
    }
  };

  return (
    <AuthPage eyebrow="CONFIRM YOUR EMAIL" title="Enter the code" description={`We sent a 6-digit code to ${email}. If you don’t see it, look in your spam folder.`}>
      <Field label="6-digit code" required value={code} onChangeText={(text) => setCode(text.replace(/\D/g, '').slice(0, 6))} onSubmitEditing={confirm} autoFocus
        keyboardType="number-pad" maxLength={6} editable={!isLoading} placeholder="••••••" autoComplete="one-time-code" textContentType="oneTimeCode"
        inputStyle={{ textAlign: 'center', fontSize: 24, letterSpacing: 10 }} />
      <Notice kind="success">{notice}</Notice>
      <Notice>{error}</Notice>
      <Button title="Confirm email" after={ArrowRight} disabled={code.length !== 6} loading={isLoading} loadingText="Checking…" onPress={confirm} />
      <LinkText title={isSending ? 'Sending…' : seconds > 0 ? `Send a new code in ${seconds}s` : 'Send a new code'} disabled={seconds > 0 || isSending} onPress={askAgain} style={{ alignSelf: 'center' }} />
      <LinkText title="Back to sign in" onPress={() => router.dismissTo({ pathname: '/login', params: { email } })} style={{ alignSelf: 'center' }} />
    </AuthPage>
  );
}
