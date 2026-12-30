import { useState } from 'react';
import { View } from 'react-native';
import { Plus, Send, Users } from 'lucide-react-native';
import { useDispatch } from 'react-redux';
import { errorText, useAddBeneficiaryMutation, useBanksQuery, useBeneficiariesQuery, useNameEnquiryMutation, useRemoveBeneficiaryMutation } from '../../store/api';
import { editTransfer } from '../../store/flow';
import { c } from '../../theme';
import { AccountCheck, bankOptions } from '../../ui/bank';
import { Button, Field, LinkText, ListTools, Notice, PageHeader, Pager, Panel, Select, T, Tile } from '../../ui/kit';
import { go, Screen, useShell } from '../../ui/shell';
import { useAccountCheck } from '../../utils/useAccountCheck';
import { named, newest, oldest, useList } from '../../utils/useList';

const EMPTY = { name: '', nameEnquiryRef: '', bankCode: '', accountNumber: '' };
const SORTS = [named((row) => row.name), newest('createdAt'), oldest('createdAt'), ['BANK', 'Bank A to Z', named((row) => row.bankName)[2]]];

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
  const { rows, total, tools, pager } = useList(saved, { textOf: (row) => `${row.name} ${row.bankName} ${row.accountNumber}`, sorts: SORTS });
  const [enquire] = useNameEnquiryMutation();
  const { bankCode, accountNumber } = form;
  const check = useAccountCheck({
    bankCode,
    accountNumber,
    done: Boolean(form.name),
    check: () => enquire({ bankCode, accountNumber }).unwrap(),
    onFound: (found) => setForm((old) => ({ ...old, name: found.accountName, nameEnquiryRef: found.nameEnquiryRef })),
  });
  // Another account must be checked again.
  const edit = (changes) => {
    setError('');
    setForm((old) => ({ ...old, ...changes, name: '', nameEnquiryRef: '' }));
  };

  const add = async () => {
    setError('');
    try {
      await addOne({ bankCode, accountNumber, nameEnquiryRef: form.nameEnquiryRef }).unwrap();
      setForm(EMPTY);
      setAdding(false);
      notify(`${form.name} was saved.`, 'success');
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
          <T color={c.slate[500]} style={{ marginTop: -10 }}>Choose the bank and type the account number. The bank gives us the name.</T>
          <Select label="Bank" required placeholder="Select a bank" searchable value={bankCode} options={bankOptions(banks)} onChange={(code) => edit({ bankCode: code })} />
          <Field label="Account number" required placeholder="10-digit account number" keyboardType="number-pad" maxLength={10} value={accountNumber} onChangeText={(text) => edit({ accountNumber: text.replace(/\D/g, '') })} />
          <AccountCheck check={check} name={form.name} />
          <Notice>{error}</Notice>
          <Button title="Save beneficiary" loading={saving} loadingText="Saving…" disabled={!form.name} onPress={add} />
        </Panel>
      )}
      {saved.length > 0 && <ListTools {...tools} placeholder="Name, bank or account number" />}
      {saved.length > 0 && !total && <T color={c.slate[500]} style={{ textAlign: 'center', padding: 24 }}>No beneficiary matches.</T>}
      {rows.map((person) => (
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
      <Pager {...pager} />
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
