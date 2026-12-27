import { useState } from 'react';
import { Pressable, View } from 'react-native';
import { ArrowRight, Landmark, Wallet } from 'lucide-react-native';
import { DEMO } from '../../config';
import { errorText, useOpenAccountMutation } from '../../store/api';
import { c } from '../../theme';
import { Button, Checks, Field, Notice, PageHeader, Panel, T, Tile } from '../../ui/kit';
import { go, Screen, useShell } from '../../ui/shell';

const TYPES = [
  ['Savings', Landmark, 'My savings', 'Save towards your goals.'],
  ['Current', Wallet, 'Everyday account', 'Everyday banking and payments.'],
];

export default function OpenAccount() {
  const { notify } = useShell();
  const [type, setType] = useState('Savings');
  const [name, setName] = useState('My savings');
  const [phone, setPhone] = useState(() => (DEMO ? `080${Math.floor(1e7 + Math.random() * 9e7)}` : ''));   // nobody types a real number in the demo
  const [amount, setAmount] = useState(DEMO ? '500000' : '1000');
  const [error, setError] = useState('');
  const [openAccount, { isLoading }] = useOpenAccountMutation();

  const submit = async () => {
    setError('');
    try {
      await openAccount({ accountHolderName: name.trim(), phone: phone.trim(), accountType: type.toUpperCase(), initialDeposit: Number(amount) }).unwrap();
      notify('Your account has been opened.', 'success');
      go('/accounts');
    } catch (failure) {
      setError(errorText(failure, 'Account could not be opened.'));
    }
  };

  return (
    <Screen>
      <PageHeader title="Open a new account" description="Choose the account that works for your day-to-day." />
      <Panel style={{ padding: 18, gap: 16 }}>
        <View style={{ flexDirection: 'row', gap: 10 }}>
          {TYPES.map(([value, icon, holder, text]) => {
            const chosen = type === value;
            return (
              <Pressable key={value} accessibilityRole="radio" accessibilityState={{ checked: chosen }} onPress={() => { setType(value); setName(holder); }}
                style={{ flex: 1, borderRadius: 16, borderWidth: chosen ? 2 : 1, borderColor: chosen ? c.brand : c.slate[200], backgroundColor: chosen ? c.gold[50] : c.white, padding: chosen ? 13 : 14 }}>
                <Tile icon={icon} size={36} bg={chosen ? c.white : c.slate[100]} color={chosen ? c.gold[800] : c.slate[500]} />
                <T size={14} w={700} style={{ marginTop: 10 }}>{value} account</T>
                <T size={12} color={c.slate[500]} style={{ marginTop: 2 }}>{text}</T>
              </Pressable>
            );
          })}
        </View>
        <Field label="Account name" required value={name} onChangeText={setName} maxLength={100} />
        <Field label="Phone number" required value={phone} onChangeText={setPhone} placeholder="08012345678" keyboardType="phone-pad" />
        <Field label="Opening deposit (NGN)" required value={amount} onChangeText={setAmount} keyboardType="decimal-pad" hint="At least ₦1,000. It is added directly to your balance." />
        <Notice>{error}</Notice>
        <Button title={`Open ${type.toLowerCase()} account`} after={ArrowRight} loading={isLoading} loadingText="Creating account…" onPress={submit}
          disabled={!name.trim() || !phone.trim() || !(Number(amount) >= 1000)} />
      </Panel>
      <Panel style={{ padding: 18, marginTop: 14 }}>
        <T size={15} w={700}>Your new account includes</T>
        <Checks items={['A unique 10-digit NUBAN account number', 'Instant internal transfers & inter-bank payouts', 'Protected real-time transaction history', 'No monthly maintenance fees']} />
      </Panel>
    </Screen>
  );
}
