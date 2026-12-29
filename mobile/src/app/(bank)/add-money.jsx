import { useEffect, useState } from 'react';
import { Pressable, View } from 'react-native';
import { ArrowRight, CreditCard, Shield } from 'lucide-react-native';
import { useDispatch } from 'react-redux';
import { DEMO, STRIPE_KEY } from '../../config';
import { api, errorText, useCreateDepositMutation, useDemoSettingsQuery, useDepositQuery } from '../../store/api';
import { c } from '../../theme';
import { accountOptions, moneyPage, useBank } from '../../ui/bank';
import { CardPayment } from '../../ui/CardPayment';
import { Badge, Button, Field, LinkText, Notice, PageHeader, Panel, Select, T, Tile } from '../../ui/kit';
import { Screen } from '../../ui/shell';
import { CARD_DEPOSIT_MIN } from '../../utils/limits';
import { isValidAmount, money, toAmountString, toMinorUnits } from '../../utils/money';
import { pay, UNKNOWN_TEXT } from '../../utils/payment';

const MAX = 5000000;
const OVER = ['COMPLETED', 'FAILED', 'EXPIRED'];

function AddMoney() {
  const { accounts } = useBank();
  const [accountId, setAccountId] = useState('');
  const [amount, setAmount] = useState('');
  const [deposit, setDeposit] = useState(null);
  const [error, setError] = useState('');
  const [create, { isLoading }] = useCreateDepositMutation();
  const { data: settings, isLoading: isAsking } = useDemoSettingsQuery(undefined, { skip: !DEMO || Boolean(STRIPE_KEY) });
  const stripeKey = STRIPE_KEY || settings?.stripePublishableKey;
  const account = accounts.find((item) => item.id === accountId) || accounts[0];

  const amountError = !amount
    ? ''
    : !isValidAmount(amount)
      ? 'Enter a valid amount.'
      : toMinorUnits(amount) < CARD_DEPOSIT_MIN * 100 || toMinorUnits(amount) > MAX * 100
        ? `Choose an amount from ${money(CARD_DEPOSIT_MIN)} to ${money(MAX)}.`
        : '';

  const start = async () => {
    setError('');
    try {
      setDeposit(await pay(create, { accountNumber: account.number, amount: toAmountString(amount) }));
    } catch (failure) {
      setError(failure.unknown ? UNKNOWN_TEXT : errorText(failure, 'Deposit could not be started.'));
    }
  };

  return (
    <Screen>
      <PageHeader title="Add money" description="Top up your account securely with a debit or credit card." />
      {deposit ? <Checkout deposit={deposit} stripeKey={stripeKey} onRestart={() => { setDeposit(null); setAmount(''); }} /> : (
        <Panel style={{ padding: 18, gap: 16 }}>
          {!stripeKey && !isAsking && <Notice kind="amber">Card payments are not set up on this server, so you cannot add money yet.</Notice>}
          <Select label="Credit to" required value={account?.id} options={accountOptions(accounts)} onChange={setAccountId} />
          <Field label="Amount (NGN)" required placeholder="50,000.00" keyboardType="decimal-pad" value={amount} onChangeText={setAmount} error={amountError}
            hint={`Minimum card deposit ${money(CARD_DEPOSIT_MIN)} · Maximum ${money(MAX)}`} />
          <View>
            <T w={600} color={c.slate[700]} style={{ marginBottom: 8 }}>Quick amounts</T>
            <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
              {[20000, 50000, 100000, 200000].map((value) => (
                <Pressable key={value} accessibilityRole="button" onPress={() => setAmount(String(value))}
                  style={{ flexGrow: 1, flexBasis: '45%', minHeight: 44, borderRadius: 12, borderWidth: 1, borderColor: amount === String(value) ? c.brand : c.slate[200], backgroundColor: amount === String(value) ? c.gold[50] : c.white, alignItems: 'center', justifyContent: 'center' }}>
                  <T w={600} color={c.slate[600]}>{money(value).slice(0, -3)}</T>
                </Pressable>
              ))}
            </View>
          </View>
          <View style={{ flexDirection: 'row', gap: 12, alignItems: 'center', borderRadius: 12, borderWidth: 1, borderColor: c.gold[100], backgroundColor: c.gold[50], padding: 13 }}>
            <Tile icon={CreditCard} size={38} bg={c.white} />
            <View style={{ flex: 1 }}><T w={700}>Secure card checkout</T><T size={12} color={c.slate[600]}>Stripe takes the payment on its own form.</T></View>
          </View>
          <Notice>{error}</Notice>
          <Button title="Continue to secure checkout" after={ArrowRight} disabled={!stripeKey || !account || !amount || Boolean(amountError)} loading={isLoading} loadingText="Initiating checkout…" onPress={start} />
        </Panel>
      )}
      <Panel style={{ padding: 18, marginTop: 14 }}>
        <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}><Shield size={17} color={c.green[600]} /><T size={15} w={700}>Protected by design</T></View>
        <T color={c.slate[500]} style={{ marginTop: 8 }}>Eli‑Pay never sees or stores your full card number or CVV.</T>
      </Panel>
    </Screen>
  );
}

function Checkout({ deposit, stripeKey, onRestart }) {
  const dispatch = useDispatch();
  const [over, setOver] = useState(false);
  const { data } = useDepositQuery(deposit.depositId, { pollingInterval: over ? 0 : 3000 });
  const status = data?.status || deposit.status;

  useEffect(() => {
    if (!OVER.includes(status)) return;
    setOver(true);
    dispatch(api.util.invalidateTags(['Account', 'Transaction']));
  }, [status, dispatch]);

  return (
    <Panel style={{ padding: 18, gap: 14 }}>
      <View style={{ flexDirection: 'row', gap: 10 }}>
        <View style={{ flex: 1 }}><T size={15} w={700}>Complete your card payment</T><T size={11} color={c.slate[500]} selectable>Deposit ref: {deposit.depositId}</T></View>
        <Badge text={status} />
      </View>
      <T size={26} w={700}>{money(deposit.amount)}</T>
      {status === 'COMPLETED' && <Notice kind="success">Payment confirmed! Your account has been credited.</Notice>}
      {status === 'EXPIRED' && <Notice>This deposit was not paid in time. Start another deposit to try again.</Notice>}
      {status === 'FAILED' && <Notice>{`The deposit did not go through${data?.failureReason ? `: ${data.failureReason}` : '.'} Start another deposit to try again.`}</Notice>}
      {!over && <T color={c.slate[500]}>Your balance updates by itself after the payment is confirmed.</T>}
      {!over && deposit.clientSecret && <CardPayment stripeKey={stripeKey} clientSecret={deposit.clientSecret} />}
      <LinkText title="Start another deposit" onPress={onRestart} />
    </Panel>
  );
}

export default moneyPage(AddMoney);
