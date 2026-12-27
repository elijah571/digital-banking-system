import React, { useEffect, useState } from 'react';
import PropTypes from 'prop-types';
import { ArrowRight, Mail } from 'lucide-react';
import { Button } from '../../components/buttons/Button';
import { Field } from '../../components/common/Field';
import { useResendVerificationMutation, useVerifyEmailMutation } from '../../store/api';

const WAIT_SECONDS = 30; // the same as EmailCodeService.WAIT

/** The page after sign-up: the person types the 6 digits from the email, or asks for a new code after 30 seconds. */
export function EmailCodePanel({ email, onConfirmed, onBack }) {
  const [code, setCode] = useState('');
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [canAskAt, setCanAskAt] = useState(() => Date.now() + WAIT_SECONDS * 1000);
  const [seconds, setSeconds] = useState(WAIT_SECONDS);
  const [verifyEmail, { isLoading }] = useVerifyEmailMutation();
  const [resend, { isLoading: isSending }] = useResendVerificationMutation();

  useEffect(() => {
    const tick = () => setSeconds(Math.max(0, Math.ceil((canAskAt - Date.now()) / 1000)));
    tick();
    const timer = setInterval(tick, 500);
    return () => clearInterval(timer);
  }, [canAskAt]);

  const confirm = async (event) => {
    event.preventDefault();
    setError('');
    setNotice('');
    try {
      await verifyEmail({ email, code }).unwrap();
      onConfirmed();
    } catch (failure) {
      setCode('');
      setError(failure?.data?.detail || 'We could not check the code. Please try again.');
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
      setError(failure?.data?.detail || 'Could not send a new code. Please try again.');
    }
  };

  return (
    <div className="fade-in">
      <span className="grid h-14 w-14 place-items-center rounded-2xl bg-gold-50 text-gold-800">
        <Mail size={26} />
      </span>
      <h2 className="mt-5 text-2xl font-bold text-ink">Enter the code</h2>
      <p className="mt-2 text-sm leading-6 text-slate-500">
        We sent a 6-digit code to <span className="break-all font-semibold text-ink">{email}</span>. If you don’t see it, look in
        your spam folder.
      </p>
      <form onSubmit={confirm} className="mt-6 space-y-4">
        <Field
          name="code"
          label="6-digit code"
          inputMode="numeric"
          autoComplete="one-time-code"
          autoFocus
          maxLength={6}
          placeholder="••••••"
          inputClassName="text-center font-mono text-2xl tracking-[0.5em]"
          value={code}
          onChange={(event) => setCode(event.target.value.replace(/\D/g, '').slice(0, 6))}
          disabled={isLoading}
          required
        />
        {notice && <p role="status" className="rounded-xl bg-green-50 p-3 text-xs font-medium text-green-800">{notice}</p>}
        {error && <p role="alert" className="rounded-xl bg-rose-50 p-3 text-xs font-medium text-rose-700">{error}</p>}
        <Button type="submit" className="w-full" disabled={code.length !== 6 || isLoading} isLoading={isLoading} loadingText="Checking…">
          Confirm email <ArrowRight size={15} />
        </Button>
      </form>
      <button
        type="button"
        className="mt-5 block w-full text-center text-xs font-semibold text-gold-800 transition hover:text-gold-900 disabled:text-slate-400"
        disabled={seconds > 0 || isSending}
        onClick={askAgain}
      >
        {isSending ? 'Sending…' : seconds > 0 ? `Send a new code in ${seconds}s` : 'Send a new code'}
      </button>
      <button type="button" className="mt-4 block w-full text-center text-xs font-semibold text-slate-500 hover:text-slate-700" onClick={onBack}>
        Back to sign in
      </button>
    </div>
  );
}

EmailCodePanel.propTypes = {
  email: PropTypes.string.isRequired,
  onConfirmed: PropTypes.func.isRequired,
  onBack: PropTypes.func.isRequired,
};
