import { useState } from 'react';
import { ArrowRight } from 'lucide-react-native';
import * as Linking from 'expo-linking';
import { StripeProvider, useStripe } from '@stripe/stripe-react-native';
import { Button, Notice } from './kit';

// The bank's own page may ask a question, and then it opens the app again. In Expo Go the address of the app is another one.
const BACK_TO_APP = Linking.createURL('add-money');

/** Stripe's own card form. The card number goes to Stripe and never to our app or our servers. */
export function CardPayment({ stripeKey, clientSecret }) {
  return (
    <StripeProvider publishableKey={stripeKey} urlScheme={BACK_TO_APP}>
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
      const ready = await initPaymentSheet({ merchantDisplayName: 'Eli-Pay', paymentIntentClientSecret: clientSecret, returnURL: BACK_TO_APP });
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
