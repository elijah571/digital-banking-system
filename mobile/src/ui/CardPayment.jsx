import { useState } from 'react';
import { ArrowRight } from 'lucide-react-native';
import { StripeProvider, useStripe } from '@stripe/stripe-react-native';
import { STRIPE_KEY } from '../config';
import { Button, Notice } from './kit';

/** Stripe's own card form. The card number goes to Stripe and never to our app or our servers. */
export function CardPayment({ clientSecret }) {
  return (
    <StripeProvider publishableKey={STRIPE_KEY} urlScheme="elipay">
      <PayButton clientSecret={clientSecret} />
    </StripeProvider>
  );
}

function PayButton({ clientSecret }) {
  const { initPaymentSheet, presentPaymentSheet } = useStripe();
  const [busy, setBusy] = useState(false);
  const [paid, setPaid] = useState(false);
  const [error, setError] = useState('');

  const pay = async () => {
    setBusy(true);
    setError('');
    try {
      const ready = await initPaymentSheet({ merchantDisplayName: 'Eli-Pay', paymentIntentClientSecret: clientSecret, returnURL: 'elipay://add-money' });
      if (ready.error) return setError(ready.error.message);
      const result = await presentPaymentSheet();
      if (!result.error) return setPaid(true);
      if (result.error.code !== 'Canceled') setError(result.error.message);
    } catch {
      setError('Card payment could not be confirmed. Please retry.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <Button title={paid ? 'Waiting for the bank…' : 'Pay securely'} after={paid ? undefined : ArrowRight} disabled={paid} loading={busy} loadingText="Opening the card form…" onPress={pay} />
      <Notice>{error}</Notice>
    </>
  );
}
