import React, { useState } from 'react';
import { Plus, Send, Users } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { Button } from '../../components/buttons/Button';
import { Field } from '../../components/common/Field';
import { BankPicker } from '../../components/common/BankPicker';
import { AccountCheck } from '../../components/common/AccountCheck';
import { ListFilters } from '../../components/common/ListFilters';
import { Pager } from '../../components/common/Pager';
import { useAccountCheck } from '../../utils/useAccountCheck';
import { named, newest, oldest, useList } from '../../utils/useList';
import { useAddBeneficiaryMutation, useBeneficiariesQuery, useRemoveBeneficiaryMutation } from '../../store/api';

const EMPTY = { name: '', nameEnquiryRef: '', bankCode: '', accountNumber: '' };
const SORTS = [named((row) => row.name), newest('createdAt'), oldest('createdAt'), ['BANK', 'Bank A to Z', named((row) => row.bankName)[2]]];

export function BeneficiariesPage({ banks = [], onEnquiry, showToast, onSend }) {
  const { data: beneficiaries = [], isLoading, isError } = useBeneficiariesQuery();
  const [add, addState] = useAddBeneficiaryMutation();
  const [remove, removeState] = useRemoveBeneficiaryMutation();
  const [isAdding, setIsAdding] = useState(false);
  const [newBeneficiary, setNewBeneficiary] = useState(EMPTY);
  const [error, setError] = useState('');

  const { rows, total, tools, pager } = useList(beneficiaries, {
    textOf: (row) => `${row.name} ${row.bankName} ${row.accountNumber}`,
    sorts: SORTS,
  });
  const { bankCode, accountNumber } = newBeneficiary;
  const check = useAccountCheck({
    bankCode,
    accountNumber,
    done: Boolean(newBeneficiary.name),
    check: () => onEnquiry({ bankCode, accountNumber }),
    onFound: (found) => setNewBeneficiary((old) => ({ ...old, name: found.accountName, nameEnquiryRef: found.nameEnquiryRef })),
  });
  const change = (fields) => {
    setError('');
    setNewBeneficiary((old) => ({ ...old, ...fields, name: '', nameEnquiryRef: '' }));
  };

  const submitBeneficiary = async (event) => {
    event.preventDefault();
    setError('');
    try {
      await add({ bankCode, accountNumber, nameEnquiryRef: newBeneficiary.nameEnquiryRef }).unwrap();
      setNewBeneficiary(EMPTY);
      setIsAdding(false);
      showToast?.(`${newBeneficiary.name} was saved.`, 'success');
    } catch (failure) {
      setError(failure?.data?.detail || 'The beneficiary could not be saved. Please try again.');
    }
  };

  const removeOne = async (beneficiary) => {
    try {
      await remove(beneficiary.id).unwrap();
      showToast?.(`${beneficiary.name} was removed.`, 'info');
    } catch (failure) {
      showToast?.(failure?.data?.detail || 'The beneficiary could not be removed.', 'error');
    }
  };

  return (
    <div className="fade-in">
      <PageHeader
        title="Saved beneficiaries"
        description="Keep trusted recipients handy for quick and accurate bank transfers."
        actions={
          <Button onClick={() => setIsAdding((open) => !open)}>
            <Plus size={15} />
            {isAdding ? 'Cancel' : 'Add beneficiary'}
          </Button>
        }
      />

      {isAdding && (
        <Panel className="mb-5 p-5 sm:p-6 fade-in">
          <h2 className="text-sm font-bold text-ink">Add a beneficiary</h2>
          <p className="mt-1 text-xs text-slate-500">
            Choose the bank and type the account number. The bank gives us the name.
          </p>
          <form onSubmit={submitBeneficiary} className="mt-5 max-w-3xl space-y-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <BankPicker label="Bank" banks={banks} value={bankCode} onChange={(bank) => change({ bankCode: bank.code })} required />
              <Field
                label="Account number"
                inputMode="numeric"
                autoComplete="off"
                maxLength="10"
                pattern="[0-9]{10}"
                placeholder="10-digit account number"
                value={accountNumber}
                onChange={(event) => change({ accountNumber: event.target.value.replace(/\D/g, '') })}
                required
              />
            </div>
            <AccountCheck check={check} name={newBeneficiary.name} />
            {error && <p role="alert" className="text-xs font-medium text-rose-700">{error}</p>}
            <Button type="submit" isLoading={addState.isLoading} loadingText="Saving…" disabled={!newBeneficiary.name || addState.isLoading}>
              Save beneficiary
            </Button>
          </form>
        </Panel>
      )}

      <div className="mb-3">
        <h2 className="text-sm font-bold text-ink">
          {beneficiaries.length} saved recipient{beneficiaries.length === 1 ? '' : 's'}
        </h2>
        <p className="mt-0.5 text-xs text-slate-500">The bank checks the name again before each transfer.</p>
      </div>
      <ListFilters {...tools} placeholder="Name, bank or account number" />

      {total ? (
        <>
        <div className="grid gap-4 lg:grid-cols-2">
          {rows.map((beneficiary) => (
            <Panel key={beneficiary.id} className="p-5">
              <div className="flex items-start gap-3">
                <span className="grid h-11 w-11 shrink-0 place-items-center rounded-xl bg-gold-50 text-sm font-bold text-gold-800">
                  {beneficiary.name
                    .split(/\s+/)
                    .slice(0, 2)
                    .map((part) => part[0])
                    .join('')
                    .toUpperCase()}
                </span>
                <div className="min-w-0 flex-1">
                  <h3 className="truncate text-sm font-bold text-ink">{beneficiary.name}</h3>
                  <p className="mt-0.5 text-xs text-slate-500">{beneficiary.bankName}</p>
                  <p className="mt-2 text-xs font-mono font-medium tracking-wide text-slate-600">
                    •••• {beneficiary.accountNumber.slice(-4)}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => removeOne(beneficiary)}
                  disabled={removeState.isLoading}
                  className="rounded-lg px-2 py-1 text-[11px] font-semibold text-slate-400 hover:bg-rose-50 hover:text-rose-700 transition"
                  aria-label={`Remove ${beneficiary.name}`}
                >
                  Remove
                </button>
              </div>
              <Button
                variant="secondary"
                className="mt-5 w-full"
                onClick={() => onSend?.(beneficiary)}
              >
                <Send size={14} /> Send money
              </Button>
            </Panel>
          ))}
        </div>
        <Pager {...pager} className="mt-4" />
        </>
      ) : (
        <Panel className="p-10 text-center">
          <span className="mx-auto grid h-12 w-12 place-items-center rounded-xl bg-slate-100 text-slate-500">
            <Users size={20} />
          </span>
          <h2 className="mt-4 text-sm font-bold text-ink">
            {isLoading ? 'Loading…' : isError ? 'The list could not be loaded' : tools.text ? 'No recipients found' : 'No beneficiaries yet'}
          </h2>
          <p className="mx-auto mt-2 max-w-md text-xs leading-5 text-slate-500">
            {tools.text
              ? 'Try searching with another name, bank, or account number.'
              : 'Add a trusted recipient to make recurring transfers faster.'}
          </p>
          {!tools.text && (
            <Button className="mt-5" onClick={() => setIsAdding(true)}>
              <Plus size={15} /> Add beneficiary
            </Button>
          )}
        </Panel>
      )}
    </div>
  );
}

export default BeneficiariesPage;
