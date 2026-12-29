import { useState } from 'react';
import { View } from 'react-native';
import { CheckCheck, ShieldCheck } from 'lucide-react-native';
import { errorText, useChangePasswordMutation, useChangePinMutation, useCurrentUserQuery, useFreezeMyAccountsMutation, useRequestPinCodeMutation } from '../../store/api';
import { c } from '../../theme';
import { isSharedLogin } from '../../config';
import { DemoInbox, useBank } from '../../ui/bank';
import { Button, Dialog, Facts, Field, Heading, LinkText, Notice, PageHeader, Panel, T, Tile } from '../../ui/kit';
import { Screen, useShell } from '../../ui/shell';

const NO_PIN = { code: '', password: '', pin: '', again: '' };
const NO_PASSWORD = { current: '', next: '', again: '' };

export default function Security() {
  const { data: user } = useCurrentUserQuery();
  const { accounts } = useBank();
  const frozen = accounts.length > 0 && accounts.every((account) => account.status === 'BLOCKED');
  const lights = [['Email verified', Boolean(user?.emailVerified)], ['Account open', accounts.length > 0 && !frozen], ['Fraud check on every transfer', true]];
  return (
    <Screen>
      <PageHeader title="Security & PIN" description="Keep your account, password and transaction PIN protected." />
      <Panel style={{ padding: 18, marginBottom: 14 }}>
        <View style={{ flexDirection: 'row', gap: 12, alignItems: 'center', marginBottom: 8 }}><Tile icon={ShieldCheck} bg={c.green[50]} color={c.green[600]} /><T size={15} w={700}>Security status</T></View>
        {lights.map(([label, on]) => (
          <View key={label} accessible accessibilityLabel={`${label}: ${on ? 'yes' : 'no'}`} style={{ flexDirection: 'row', justifyContent: 'space-between', paddingVertical: 7 }}>
            <T color={c.slate[600]}>{label}</T><CheckCheck size={17} color={on ? c.green[600] : c.slate[300]} />
          </View>
        ))}
      </Panel>
      <Freeze accounts={accounts} frozen={frozen} />
      <ChangePin />
      <ChangePassword />
    </Screen>
  );
}

function Freeze({ accounts, frozen }) {
  const { notify } = useShell();
  const [asking, setAsking] = useState(false);
  const [error, setError] = useState('');
  const [freezeAccounts, { isLoading }] = useFreezeMyAccountsMutation();

  const freeze = async () => {
    setError('');
    try {
      await freezeAccounts().unwrap();
      setAsking(false);
      notify('Your account is frozen.', 'success');
    } catch (failure) {
      setError(errorText(failure, 'Your account is NOT frozen yet. Please try again.'));
    }
  };

  return (
    <Panel style={{ padding: 18, marginBottom: 14, borderColor: c.rose[200] }}>
      <T size={15} w={700} color={c.rose[800]}>Is your money in danger?</T>
      <T color={c.slate[600]} style={{ marginTop: 6 }}>
        {frozen
          ? 'Your account is frozen, and no money can leave it. Our staff will open it again after they check that it is you. Change your password too, because that signs out every other device.'
          : 'Freeze your account at once, so nobody can send money from it. Only our staff can open it again.'}
      </T>
      {!frozen && <Button variant="danger" title="Freeze my account" disabled={!accounts.length} onPress={() => { setError(''); setAsking(true); }} style={{ marginTop: 14 }} />}
      {asking && (
        <Dialog onClose={() => setAsking(false)} locked={isLoading}>
          <T size={18} w={700} style={{ paddingRight: 24 }}>Freeze your account?</T>
          <Facts rows={accounts.map((account) => [account.name, account.number])} />
          <T color={c.slate[600]} style={{ marginVertical: 10 }}>It works at once. You cannot send or receive transfers, withdraw or undo this yourself. Two members of staff must open the account again. A payment that you already sent is not stopped.</T>
          <Notice>{error}</Notice>
          <View style={{ gap: 9, marginTop: 12 }}>
            <Button variant="danger" title="Freeze my account" loading={isLoading} loadingText="Freezing…" onPress={freeze} />
            <Button variant="secondary" title="Cancel" disabled={isLoading} onPress={() => setAsking(false)} />
          </View>
        </Dialog>
      )}
    </Panel>
  );
}

function ChangePin() {
  const { data: user } = useCurrentUserQuery();
  const { notify } = useShell();
  const [form, setForm] = useState(NO_PIN);
  const [sent, setSent] = useState(false);
  const [error, setError] = useState('');
  const [requestCode, codeState] = useRequestPinCodeMutation();
  const [changePin, pinState] = useChangePinMutation();
  const digits = (key, length) => (text) => setForm({ ...form, [key]: text.replace(/\D/g, '').slice(0, length) });
  const cancel = () => { setSent(false); setForm(NO_PIN); setError(''); };

  const submit = async () => {
    setError('');
    if (!sent) {
      try {
        await requestCode().unwrap();
        setSent(true);
        notify('We sent a code to your email.', 'success');
      } catch (failure) {
        setError(errorText(failure, 'Could not send a PIN verification code.'));
        if (failure?.status === 429) setSent(true);   // a code was sent a moment ago, so let the person type it
      }
      return;
    }
    if (form.pin !== form.again) return setError('The new PINs do not match.');
    try {
      await changePin({ code: form.code, password: form.password, pin: form.pin }).unwrap();
      cancel();
      notify('Your transaction PIN was changed.', 'success');
    } catch (failure) {
      setError(errorText(failure, 'Transaction PIN could not be changed.'));
    }
  };

  const ready = !sent || (form.code.length === 6 && form.password && form.pin.length === 4 && form.again.length === 4);
  return (
    <Panel style={{ padding: 18, marginBottom: 14 }}>
      <Heading title="Transaction PIN" />
      <T color={c.slate[500]}>We’ll email you a one-time code before you change your 4-digit PIN.</T>
      <View style={{ gap: 14, marginTop: 16 }}>
        {sent && isSharedLogin(user?.email) && <DemoInbox />}
        {sent && (
          <>
            <Field label="Email verification code" required placeholder="Enter 6-digit code" keyboardType="number-pad" autoComplete="one-time-code" textContentType="oneTimeCode" value={form.code} onChangeText={digits('code', 6)} />
            <Field label="Account password" required secureTextEntry autoCapitalize="none" value={form.password} onChangeText={(password) => setForm({ ...form, password })} />
            <Field label="New 4-digit PIN" required secureTextEntry keyboardType="number-pad" placeholder="••••" value={form.pin} onChangeText={digits('pin', 4)} />
            <Field label="Confirm new PIN" required secureTextEntry keyboardType="number-pad" placeholder="••••" value={form.again} onChangeText={digits('again', 4)} />
          </>
        )}
        <Notice>{error}</Notice>
        <Button title={sent ? 'Update transaction PIN' : 'Email me a code'} disabled={!ready} loading={codeState.isLoading || pinState.isLoading} loadingText="Please wait…" onPress={submit} />
        {sent && <LinkText title="Cancel" onPress={cancel} style={{ alignSelf: 'center' }} />}
      </View>
    </Panel>
  );
}

function ChangePassword() {
  const { notify } = useShell();
  const [form, setForm] = useState(NO_PASSWORD);
  const [error, setError] = useState('');
  const [changePassword, { isLoading }] = useChangePasswordMutation();
  const set = (key) => (text) => setForm({ ...form, [key]: text });

  const submit = async () => {
    setError('');
    if (form.next.length < 8) return setError('Choose a password with at least 8 characters.');
    if (form.next !== form.again) return setError('The new passwords do not match.');
    try {
      await changePassword({ currentPassword: form.current, newPassword: form.next }).unwrap();
      setForm(NO_PASSWORD);
      notify('Your password was changed.', 'success');
    } catch (failure) {
      setError(errorText(failure, 'Password could not be changed.'));
    }
  };

  return (
    <Panel style={{ padding: 18, gap: 14 }}>
      <Heading title="Password & sign-in" />
      <Field label="Current password" required secureTextEntry autoCapitalize="none" autoComplete="current-password" value={form.current} onChangeText={set('current')} />
      <Field label="New password" required secureTextEntry autoCapitalize="none" autoComplete="new-password" value={form.next} onChangeText={set('next')} hint="At least 8 characters" />
      <Field label="Confirm new password" required secureTextEntry autoCapitalize="none" autoComplete="new-password" value={form.again} onChangeText={set('again')} />
      <Notice>{error}</Notice>
      <Button title="Change password" disabled={!form.current || !form.next || !form.again} loading={isLoading} loadingText="Updating password…" onPress={submit} />
    </Panel>
  );
}
