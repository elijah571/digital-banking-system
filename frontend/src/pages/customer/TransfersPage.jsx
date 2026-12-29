import React, { useState } from 'react';
import PropTypes from 'prop-types';
import { ArrowRight, BadgeCheck, Check, Clock3, ShieldCheck } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { Button } from '../../components/buttons/Button';
import { Field } from '../../components/common/Field';
import { money } from '../../data';
import { useTransferLimitsQuery } from '../../store/api';
import { isValidAmount } from '../../utils/money';
import { BANK_PAYOUT_MIN, INTERNAL_TRANSFER_MIN } from '../../utils/limits';

export function TransfersPage({
  accounts = [],
  transfer,
  setTransfer,
  onSubmit,
  onEnquiry,
  bankOptions = [],
  demoRecipient,
}) {
  const [enquiryDone, setEnquiryDone] = useState(Boolean(transfer.recipientName));
  const [enquiryLoading, setEnquiryLoading] = useState(false);
  const [enquiryError, setEnquiryError] = useState('');

  const source = accounts.find((account) => account.id === transfer.accountId) || accounts[0];
  const { currentData: limits } = useTransferLimitsQuery(source?.number, {
    skip: !source,
    refetchOnMountOrArgChange: true,
  });
  const usedPercent =
    Number(limits?.dailyLimit) > 0 ? Math.min(100, (Number(limits.usedToday) / Number(limits.dailyLimit)) * 100) : 0;

  const minimum = transfer.type === 'Internal transfer' ? INTERNAL_TRANSFER_MIN : BANK_PAYOUT_MIN;

  const update = (key, value) => {
    setTransfer((old) => ({ ...old, [key]: value }));
  };

  const handleEnquiry = async () => {
    setEnquiryLoading(true);
    setEnquiryError('');
    try {
      const result = await onEnquiry?.();
      if (result?.accountName) {
        setTransfer((old) => ({
          ...old,
          recipientName: result.accountName,
          nameEnquiryRef: result.nameEnquiryRef || '',
        }));
        setEnquiryDone(true);
      }
    } catch (err) {
      setEnquiryError(
        err?.data?.detail || err?.data?.message || err?.message || 'Could not verify recipient account. Check details.'
      );
      setEnquiryDone(false);
    } finally {
      setEnquiryLoading(false);
    }
  };

  return (
    <div className="fade-in">
      <PageHeader
        title="Send money"
        description="Move money to another Eli‑Pay customer or to an external bank account."
      />
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-[minmax(0,1.35fr)_minmax(260px,0.65fr)]">
        <Panel className="p-5 sm:p-7">
          <div className="mb-6 flex items-center gap-3">
            {[
              ['1', 'Recipient'],
              ['2', 'Amount'],
              ['3', 'Review'],
            ].map(([num, label], index) => (
              <div key={num} className="flex items-center gap-2">
                <span
                  className={`grid h-7 w-7 place-items-center rounded-full text-[11px] font-bold ${
                    index === 0
                      ? 'bg-brand text-ink'
                      : 'bg-slate-100 text-slate-400'
                  }`}
                >
                  {num}
                </span>
                <span
                  className={`text-xs font-semibold ${
                    index === 0 ? 'text-ink' : 'text-slate-400'
                  }`}
                >
                  {label}
                </span>
                {index < 2 && <span className="mx-1 h-px w-5 bg-slate-200 sm:w-9" />}
              </div>
            ))}
          </div>

          {demoRecipient && (
            <div className="mb-5 rounded-xl border border-gold-200 bg-gold-50/70 p-3.5 text-xs leading-5 text-slate-700">
              <p>
                <b>Demo:</b> pay another customer, Bola. An unusual amount, such as ₦700,000, asks for an email code. For another
                bank, choose Simulated Bank Alpha and any 10 digits that do not end in 0 or 9.
              </p>
              <button
                type="button"
                className="mt-1 font-semibold text-gold-800 underline"
                onClick={() => {
                  setTransfer((old) => ({
                    ...old, type: 'Internal transfer', accountNumber: demoRecipient, bank: '', bankCode: '', recipientName: '', nameEnquiryRef: '',
                  }));
                  setEnquiryDone(false);
                  setEnquiryError('');
                }}
              >
                Use Bola’s account number
              </button>
            </div>
          )}

          <form onSubmit={onSubmit} className="space-y-4">
            <Field
              label="Transfer type"
              as="select"
              value={transfer.type}
              onChange={(e) => {
                // Another kind of transfer goes to another account, so the bank and the checked name are not right any more.
                setTransfer((old) => ({ ...old, type: e.target.value, bank: '', bankCode: '', recipientName: '', nameEnquiryRef: '' }));
                setEnquiryDone(false);
                setEnquiryError('');
              }}
            >
              <option value="Bank transfer">To another bank</option>
              <option value="Internal transfer">To Eli‑Pay</option>
            </Field>

            {transfer.type === 'Bank transfer' && (
              <Field
                label="Destination bank"
                as="select"
                value={transfer.bankCode || ''}
                onChange={(e) => {
                  const selected = bankOptions.find((b) => b.code === e.target.value);
                  setTransfer((old) => ({
                    ...old,
                    bankCode: e.target.value,
                    bank: selected?.name || '',
                    recipientName: '',
                    nameEnquiryRef: '',
                  }));
                  setEnquiryDone(false);
                  setEnquiryError('');
                }}
                required
              >
                <option value="">Select a bank</option>
                {bankOptions.map((bank) => (
                  <option key={bank.code} value={bank.code}>
                    {bank.name}
                  </option>
                ))}
              </Field>
            )}

            <div className="grid gap-3 sm:grid-cols-[1fr_auto] sm:items-end">
              <Field
                label="Account number"
                placeholder="Enter 10-digit account number"
                inputMode="numeric"
                maxLength={10}
                value={transfer.accountNumber}
                onChange={(e) => {
                  update('accountNumber', e.target.value.replace(/\D/g, ''));
                  setEnquiryDone(false);
                  setEnquiryError('');
                  update('recipientName', '');
                }}
                required
              />
              <Button
                type="button"
                variant="secondary"
                className="h-[44px]"
                onClick={handleEnquiry}
                disabled={
                  transfer.accountNumber?.length !== 10 ||
                  (transfer.type === 'Bank transfer' && !transfer.bankCode) ||
                  enquiryLoading
                }
                isLoading={enquiryLoading}
                loadingText="Verifying…"
              >
                Verify account
              </Button>
            </div>

            {enquiryDone && transfer.recipientName && (
              <div className="flex items-center gap-2 rounded-xl border border-green-100 bg-green-50 px-3.5 py-3 text-xs font-semibold text-green-800 fade-in">
                <BadgeCheck size={16} className="text-green-700 shrink-0" />
                <span>Account verified · {transfer.recipientName}</span>
              </div>
            )}

            {enquiryError && (
              <p role="alert" className="rounded-xl bg-rose-50 p-3 text-xs text-rose-700">
                {enquiryError}
              </p>
            )}

            <Field
              label="From account"
              as="select"
              value={transfer.accountId || accounts[0]?.id || ''}
              onChange={(e) => update('accountId', e.target.value)}
              required
            >
              {accounts.map((account) => (
                <option key={account.id} value={account.id}>
                  {account.name} · •••• {account.lastFour} · {money(account.balance)}
                </option>
              ))}
            </Field>

            <Field
              label="Amount (NGN)"
              type="number"
              placeholder="0.00"
              min={minimum}
              step="0.01"
              value={transfer.amount}
              onChange={(e) => update('amount', e.target.value)}
              required
              hint={`Minimum transfer amount: ${money(minimum)}`}
            />

            <Field
              label="Description (optional)"
              placeholder="What is this transfer for?"
              value={transfer.note}
              onChange={(e) => update('note', e.target.value)}
            />

            <Button
              type="submit"
              className="mt-2 w-full"
              disabled={!transfer.recipientName || !isValidAmount(transfer.amount)}
            >
              Continue to review <ArrowRight size={15} />
            </Button>
          </form>
        </Panel>

        <div className="space-y-4">
          <Panel className="p-5">
            <div className="flex items-center gap-2">
              <ShieldCheck size={17} className="text-green-600" />
              <h3 className="text-sm font-bold text-ink">Safe transfers</h3>
            </div>
            <ul className="mt-4 space-y-3">
              {[
                'The recipient’s name is checked before you send',
                'Your PIN protects every transfer',
                'Unusual transfers need a code from your email',
              ].map((item) => (
                <li key={item} className="flex items-start gap-2 text-xs text-slate-600">
                  <Check size={14} className="mt-0.5 shrink-0 text-green-600" />
                  {item}
                </li>
              ))}
            </ul>
          </Panel>

          <Panel className="p-5">
            <div className="flex items-center gap-2">
              <Clock3 size={16} className="text-gold-800" />
              <h3 className="text-sm font-bold text-ink">Bank transfer limits</h3>
            </div>
            <div className="mt-4 space-y-3 text-xs">
              <div className="flex justify-between">
                <span className="text-slate-500">Daily limit</span>
                <b className="text-ink">{limits ? money(Number(limits.dailyLimit)) : '—'}</b>
              </div>
              <div className="flex justify-between">
                <span className="text-slate-500">Used today</span>
                <b className="text-ink">{limits ? money(Number(limits.usedToday)) : '—'}</b>
              </div>
              <div className="h-1.5 overflow-hidden rounded-full bg-slate-100">
                <div className="h-full rounded-full bg-brand" style={{ width: `${usedPercent}%` }} />
              </div>
              <p className="text-[11px] leading-5 text-slate-500">
                For transfers to other banks and withdrawals from this account.
              </p>
            </div>
          </Panel>

          <div className="rounded-2xl border border-slate-200 bg-white p-4 text-[11px] leading-5 text-slate-500">
            Always confirm the recipient’s name before you send. Eli‑Pay will never ask you to share your PIN or one-time code.
          </div>
        </div>
      </div>
    </div>
  );
}

TransfersPage.propTypes = {
  accounts: PropTypes.array,
  transfer: PropTypes.shape({
    amount: PropTypes.oneOfType([PropTypes.number, PropTypes.string]),
    recipientName: PropTypes.string,
    note: PropTypes.string,
  }).isRequired,
  setTransfer: PropTypes.func.isRequired,
  onSubmit: PropTypes.func.isRequired,
  onEnquiry: PropTypes.func,
  bankOptions: PropTypes.array,
};

export default TransfersPage;
