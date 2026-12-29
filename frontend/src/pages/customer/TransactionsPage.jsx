import React, { useMemo, useState } from 'react';
import { Download, Search } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { Button } from '../../components/buttons/Button';
import { useLazyAccountStatementQuery } from '../../store/api';
import { saveFile, statementCsv } from '../../utils/statement';
import { TransactionTable } from '../../components/transactions/TransactionTable';

export function TransactionsPage({
  transactions = [],
  onSelect,
  accounts = [],
}) {
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState('All activity');

  const filtered = useMemo(() => {
    return transactions.filter((tx) => {
      const matchesText = `${tx.title} ${tx.id} ${tx.type}`.toLowerCase().includes(query.toLowerCase());
      const matchesType =
        filter === 'All activity' ||
        (filter === 'Money in' ? tx.amount > 0 : tx.amount < 0);
      return matchesText && matchesType;
    });
  }, [transactions, query, filter]);

  // Asked for at the moment of the click, so the last transfer is on it. The bank sends at most 200 lines at a time.
  const [loadPage] = useLazyAccountStatementQuery();
  const [preparing, setPreparing] = useState(false);
  const [statementError, setStatementError] = useState('');
  const downloadStatement = async () => {
    setPreparing(true);
    setStatementError('');
    try {
      const accountNumber = accounts[0].number;
      const lines = [];
      let afterLineId;
      do {
        const page = await loadPage({ accountNumber, afterLineId, size: 200 }).unwrap();
        lines.push(...page.content);
        afterLineId = page.nextAfterLineId;
      } while (afterLineId);
      saveFile(`statement-${accountNumber}.csv`, statementCsv(lines));
    } catch (failure) {
      setStatementError(failure?.data?.detail || 'The statement could not be made. Please try again.');
    } finally {
      setPreparing(false);
    }
  };

  return (
    <div className="fade-in">
      <PageHeader
        title="Transaction history"
        description="Track every movement and debit/credit across your accounts."
        actions={
          <Button
            variant="secondary"
            onClick={downloadStatement}
            disabled={!accounts.length}
            isLoading={preparing}
            loadingText="Preparing…"
          >
            <Download size={15} /> Download statement
          </Button>
        }
      />

      {statementError && <p role="alert" className="mb-4 rounded-xl bg-rose-50 p-3 text-xs text-rose-700">{statementError}</p>}
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div className="inline-flex rounded-xl border border-slate-200 bg-white p-1">
          {['All activity', 'Money in', 'Money out'].map((tab) => (
            <button
              key={tab}
              onClick={() => setFilter(tab)}
              className={`rounded-lg px-3 py-2 text-xs font-semibold transition ${
                filter === tab
                  ? 'bg-brand text-ink shadow-sm'
                  : 'text-slate-500 hover:bg-slate-50'
              }`}
            >
              {tab}
            </button>
          ))}
        </div>

        <label className="relative min-w-[200px] flex-1 sm:w-64 sm:flex-none">
          <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Search activity..."
            className="form-control pl-9"
          />
        </label>
      </div>

      <Panel className="overflow-hidden">
        <div className="flex items-center justify-between border-b border-slate-100 px-5 py-4">
          <div>
            <h2 className="text-sm font-bold text-ink">All transactions</h2>
            <p className="mt-0.5 text-[10px] text-slate-400">{filtered.length} matching records</p>
          </div>
        </div>

        <TransactionTable rows={filtered} onSelect={onSelect} />

        <div className="border-t border-slate-100 px-5 py-3 text-[10px] text-slate-400">
          Showing {filtered.length} of {transactions.length} loaded transactions
        </div>
      </Panel>

    </div>
  );
}

export default TransactionsPage;
