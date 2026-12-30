import React, { useState } from 'react';
import PropTypes from 'prop-types';
import { Download } from 'lucide-react';
import { Modal } from './Modal';
import { Button } from '../buttons/Button';
import { useLazyAccountStatementQuery } from '../../store/api';
import { saveFile, statementCsv, statementParts } from '../../utils/statement';
import { statementPdf } from '../../utils/pdf';

const FORMATS = [
  ['pdf', 'PDF', 'To read, print or send'],
  ['csv', 'CSV', 'To open in Excel or Google Sheets'],
];

/** The statement of an account, as the file that the customer chooses. */
export function StatementModal({ account, customerName, onClose }) {
  const [format, setFormat] = useState('pdf');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [loadPage] = useLazyAccountStatementQuery();

  // Asked for at the moment of the click, so the last transfer is on it. The bank sends at most 200 lines at a time.
  const save = async () => {
    setBusy(true);
    setError('');
    try {
      const accountNumber = account.number;
      const lines = [];
      let afterLineId;
      do {
        const page = await loadPage({ accountNumber, afterLineId, size: 200 }).unwrap();
        lines.push(...page.content);
        afterLineId = page.nextAfterLineId;
      } while (afterLineId);
      let file;
      if (format === 'csv') file = statementCsv(lines);
      else {
        const { facts, rows } = statementParts(lines, { accountNumber, customerName });
        file = await statementPdf(facts, rows);
      }
      saveFile(`elipay-statement-${accountNumber}.${format}`, file);
      onClose();
    } catch (failure) {
      setError(failure?.data?.detail || 'The statement could not be made. Please try again.');
      setBusy(false);
    }
  };

  return (
    <Modal title="Download statement" subtitle={`Every movement of the account ending ${account.number.slice(-4)}`} onClose={busy ? undefined : onClose} showClose={!busy}>
      <fieldset disabled={busy} className="space-y-2">
        <legend className="mb-2 text-[13px] font-semibold text-slate-700">File format</legend>
        {FORMATS.map(([value, name, use]) => (
          <label key={value} className={`flex cursor-pointer items-center gap-3 rounded-xl border p-3.5 ${format === value ? 'border-brand bg-gold-50/60' : 'border-slate-200'}`}>
            <input type="radio" name="format" value={value} checked={format === value} onChange={() => setFormat(value)} />
            <span className="text-sm font-semibold text-ink">{name}<span className="block text-xs font-normal text-slate-500">{use}</span></span>
          </label>
        ))}
      </fieldset>
      {error && <p role="alert" className="mt-3 rounded-xl bg-rose-50 p-3 text-xs text-rose-700">{error}</p>}
      <Button className="mt-5 w-full" onClick={save} isLoading={busy} loadingText="Preparing…"><Download size={15} /> Download</Button>
    </Modal>
  );
}

StatementModal.propTypes = {
  account: PropTypes.shape({ number: PropTypes.string.isRequired }).isRequired,
  customerName: PropTypes.string,
  onClose: PropTypes.func.isRequired,
};

export default StatementModal;
