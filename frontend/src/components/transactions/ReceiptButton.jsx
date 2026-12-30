import React, { useState } from 'react';
import PropTypes from 'prop-types';
import { Download } from 'lucide-react';
import { Button } from '../buttons/Button';
import { saveFile } from '../../utils/statement';
import { receiptPdf } from '../../utils/pdf';

/** Saves the receipt as a PDF file. */
export function ReceiptButton({ amount, rows, reference, variant = 'secondary', className = '' }) {
  const [state, setState] = useState('');
  const save = async () => {
    setState('busy');
    try {
      const name = String(reference || 'payment').replace(/[^A-Za-z0-9-]+/g, '-');
      saveFile(`elipay-receipt-${name}.pdf`, await receiptPdf(amount, rows));
      setState('');
    } catch {
      setState('failed');
    }
  };
  return (
    <div className={className}>
      <Button variant={variant} className="w-full" onClick={save} isLoading={state === 'busy'} loadingText="Preparing…">
        <Download size={15} /> Download receipt (PDF)
      </Button>
      {state === 'failed' && <p role="alert" className="mt-2 text-xs text-rose-700">The receipt could not be made. Please try again.</p>}
    </div>
  );
}

ReceiptButton.propTypes = {
  amount: PropTypes.string.isRequired,
  rows: PropTypes.array.isRequired,
  reference: PropTypes.oneOfType([PropTypes.string, PropTypes.number]),
  variant: PropTypes.string,
  className: PropTypes.string,
};

export default ReceiptButton;
