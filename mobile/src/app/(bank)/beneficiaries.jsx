import { useState } from 'react';
import { View } from 'react-native';
import { Plus, Send, Users } from 'lucide-react-native';
import { useDispatch } from 'react-redux';
import { errorText, useAddBeneficiaryMutation, useBanksQuery, useBeneficiariesQuery, useRemoveBeneficiaryMutation } from '../../store/api';
import { editTransfer } from '../../store/flow';
import { c } from '../../theme';
import { Button, Field, LinkText, Notice, PageHeader, Panel, Select, T, Tile } from '../../ui/kit';
import { go, Screen, useShell } from '../../ui/shell';

const EMPTY = { name: '', bankCode: '', accountNumber: '' };

export default function Beneficiaries() {
  const dispatch = useDispatch();
  const { notify } = useShell();
  const { data: saved = [], isLoading, isError } = useBeneficiariesQuery();
  const [addOne, { isLoading: saving }] = useAddBeneficiaryMutation();
  const [removeOne] = useRemoveBeneficiaryMutation();
  const [error, setError] = useState('');
  const { data: banks = [] } = useBanksQuery();
  const [adding, setAdding] = useState(false);
  const [form, setForm] = useState(EMPTY);

  const add = async () => {
    setError('');
    try {
      await addOne({ ...form, name: form.name.trim() }).unwrap();
      setForm(EMPTY);
      setAdding(false);
      notify('Beneficiary saved.', 'success');
    } catch (failure) {
      setError(errorText(failure, 'The beneficiary could not be saved.'));
    }
  };

  const remove = async (person) => {
    try {
      await removeOne(person.id).unwrap();
      notify(`${person.name} was removed.`);
    } catch (failure) {
      notify(errorText(failure, 'The beneficiary could not be removed.'), 'error');
    }
  };

  const send = (person) => {
    dispatch(editTransfer({
      type: person.own ? 'Internal transfer' : 'Bank transfer', bank: person.own ? '' : person.bankName, bankCode: person.own ? '' : person.bankCode,
      accountNumber: person.accountNumber, recipientName: '', nameEnquiryRef: '', note: '',
    }));
    go('/transfers');
  };

  return (
    <Screen>
      <PageHeader title="Saved beneficiaries" description="Keep trusted recipients handy for quick and accurate transfers.">
        <Button icon={adding ? undefined : Plus} variant={adding ? 'secondary' : 'primary'} title={adding ? 'Cancel' : 'Add beneficiary'} onPress={() => setAdding(!adding)} />
      </PageHeader>
      {adding && (
        <Panel style={{ padding: 18, gap: 16, marginBottom: 14 }}>
          <T size={15} w={700}>Add a beneficiary</T>
          <Field label="Recipient name" required placeholder="Full legal name" maxLength={120} value={form.name} onChangeText={(name) => setForm({ ...form, name })} />
          <Select label="Bank" required placeholder="Select a bank" value={form.bankCode} options={banks.map((bank) => ({ value: bank.code, label: bank.name }))} onChange={(bankCode) => setForm({ ...form, bankCode })} />
          <Field label="Account number" required placeholder="10-digit account number" keyboardType="number-pad" maxLength={10} value={form.accountNumber} onChangeText={(text) => setForm({ ...form, accountNumber: text.replace(/\D/g, '') })}
            hint="Saved to your profile, so you see it on every device." />
          <Notice>{error}</Notice>
          <Button title="Save beneficiary" loading={saving} loadingText="Saving…" disabled={!form.name.trim() || !form.bankCode || form.accountNumber.length !== 10} onPress={add} />
        </Panel>
      )}
      {saved.map((person) => (
        <Panel key={person.id} style={{ padding: 18, marginBottom: 14 }}>
          <View style={{ flexDirection: 'row', gap: 12 }}>
            <View style={{ width: 44, height: 44, borderRadius: 12, backgroundColor: c.gold[50], alignItems: 'center', justifyContent: 'center' }}>
              <T size={14} w={700} color={c.gold[800]}>{person.name.split(/\s+/).slice(0, 2).map((part) => part[0]).join('').toUpperCase()}</T>
            </View>
            <View style={{ flex: 1 }}>
              <T size={14} w={700} numberOfLines={1}>{person.name}</T>
              <T color={c.slate[500]}>{person.bankName} · •••• {person.accountNumber.slice(-4)}</T>
            </View>
            <LinkText title="Remove" size={12} color={c.slate[500]} onPress={() => remove(person)} />
          </View>
          <Button variant="secondary" icon={Send} title="Send money" style={{ marginTop: 14 }} onPress={() => send(person)} />
        </Panel>
      ))}
      {!saved.length && !adding && (
        <Panel style={{ padding: 30, alignItems: 'center' }}>
          <Tile icon={Users} size={48} bg={c.slate[100]} color={c.slate[500]} />
          <T size={15} w={700} style={{ marginTop: 14 }}>{isLoading ? 'Loading…' : isError ? 'The list could not be loaded' : 'No beneficiaries yet'}</T>
          <T color={c.slate[500]} style={{ marginTop: 5, textAlign: 'center' }}>Add a trusted recipient to make your next transfer faster.</T>
        </Panel>
      )}
    </Screen>
  );
}
