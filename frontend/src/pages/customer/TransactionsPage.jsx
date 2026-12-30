import React, { useState } from 'react';
import { Download } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { Pager } from '../../components/common/Pager';
import { ListFilters } from '../../components/common/ListFilters';
import { Button } from '../../components/buttons/Button';
import { StatementModal } from '../../components/modals/StatementModal';
import { TransactionTable } from '../../components/transactions/TransactionTable';
import { highest, lowest, useList } from '../../utils/useList';

const KINDS = [['', 'All activity'], ['in', 'Money in'], ['out', 'Money out']];
const size = (row) => Math.abs(row.amount);
const SORTS = [['NEWEST', 'Newest first', (a, b) => b.at - a.at], ['OLDEST', 'Oldest first', (a, b) => a.at - b.at], highest(size), lowest(size)];

export function TransactionsPage({ transactions = [], onSelect, accounts = [], customerName }) {
  const [kind, setKind] = useState('');
  const [saving, setSaving] = useState(false);
  const { rows, total, tools, pager } = useList(
    transactions.filter((row) => !kind || (kind === 'in' ? row.amount > 0 : row.amount < 0)),
    { textOf: (row) => `${row.title} ${row.id} ${row.type} ${row.status} ${size(row)}`, sorts: SORTS, about: kind }
  );

  return (
    <div className="fade-in">
      <PageHeader
        title="Transaction history"
        description="Track every movement and debit/credit across your accounts."
        actions={
          <Button variant="secondary" onClick={() => setSaving(true)} disabled={!accounts.length}>
            <Download size={15} /> Download statement
          </Button>
        }
      />

      <ListFilters {...tools} placeholder="Name, reference or amount" options={KINDS} value={kind} onChange={setKind} />
      <Panel className="overflow-hidden">
        <div className="border-b border-slate-100 px-5 py-4">
          <h2 className="text-sm font-bold text-ink">{total} transaction{total === 1 ? '' : 's'}</h2>
        </div>
        <TransactionTable rows={rows} onSelect={onSelect} empty={transactions.length ? 'No transaction matches.' : undefined} />
        <Pager {...pager} />
      </Panel>

      {saving && <StatementModal account={accounts[0]} customerName={customerName} onClose={() => setSaving(false)} />}
    </div>
  );
}

export default TransactionsPage;
