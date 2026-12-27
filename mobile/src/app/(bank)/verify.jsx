import { useState } from 'react';
import { View } from 'react-native';
import { router } from 'expo-router';
import { ArrowLeft, ArrowRight, LockKeyhole } from 'lucide-react-native';
import { useSelector } from 'react-redux';
import { isSharedLogin } from '../../config';
import { errorText, useCurrentUserQuery, useVerifyTransferMutation } from '../../store/api';
import { c } from '../../theme';
import { DemoInbox } from '../../ui/bank';
import { Button, Facts, Field, Notice, PageHeader, Panel, T } from '../../ui/kit';
import { Screen } from '../../ui/shell';
import { money } from '../../utils/money';

export default function Verify() {
  const result = useSelector((state) => state.flow.result);
  const { data: user } = useCurrentUserQuery();
  const [code, setCode] = useState('');
  const [error, setError] = useState('');
  const [verify, { isLoading }] = useVerifyTransferMutation();

  const submit = async () => {
    if (code.length !== 6 || isLoading) return;
    setError('');
    try {
      await verify({ transactionId: result.id, otp: code }).unwrap();
      router.back();
    } catch (failure) {
      setCode('');
      setError(errorText(failure, 'That verification code was not accepted.'));
    }
  };

  if (!result) return null;
  return (
    <Screen>
      <PageHeader title="Verify transfer" description="One more check, because this transfer is unusual for you.">
        <Button variant="secondary" icon={ArrowLeft} title="Back" onPress={() => router.back()} />
      </PageHeader>
      <Panel style={{ padding: 18 }}>
        <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}><LockKeyhole size={17} color={c.gold[800]} /><T size={15} w={700}>Confirm it’s really you</T></View>
        <T color={c.slate[500]} style={{ marginTop: 8, marginBottom: 18 }}>We sent a 6-digit code to your verified email address. Enter it within 5 minutes to complete your transfer.</T>
        <Field label="Enter 6-digit verification code" value={code} onChangeText={(text) => setCode(text.replace(/\D/g, '').slice(0, 6))} maxLength={6} placeholder="••••••"
          keyboardType="number-pad" autoComplete="one-time-code" textContentType="oneTimeCode" editable={!isLoading} onSubmitEditing={submit}
          inputStyle={{ textAlign: 'center', fontSize: 24, letterSpacing: 10 }} />
        <Notice style={{ marginTop: 12 }}>{error}</Notice>
        <Button style={{ marginTop: 16 }} title="Verify and complete transfer" after={ArrowRight} disabled={code.length !== 6} loading={isLoading} loadingText="Verifying code…" onPress={submit} />
        <T size={12} color={c.slate[500]} style={{ marginTop: 14 }}>Never share a verification code with anyone. Eli‑Pay staff will never ask for this code.</T>
      </Panel>
      {isSharedLogin(user?.email) && <DemoInbox />}
      <Panel style={{ paddingHorizontal: 18, paddingVertical: 6, marginTop: 14 }}>
        <Facts rows={[['Amount', money(result.amount)], ['Recipient', result.recipientName], ['Bank', result.bank]]} />
      </Panel>
    </Screen>
  );
}
