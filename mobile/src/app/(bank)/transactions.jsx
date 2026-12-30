import { useRef, useState } from 'react';
import { FlatList, View } from 'react-native';
import { Download } from 'lucide-react-native';
import { errorText, useCurrentUserQuery, useLazyAccountStatementQuery } from '../../store/api';
import { c } from '../../theme';
import { TransactionDialog, TransactionRow, useBank } from '../../ui/bank';
import { Button, Dialog, ListTools, Notice, PageHeader, Pager, T } from '../../ui/kit';
import { Screen, useShell } from '../../ui/shell';
import { shareStatement } from '../../utils/statement';
import { highest, lowest, useList } from '../../utils/useList';

const KINDS = [['', 'All activity'], ['in', 'Money in'], ['out', 'Money out']];
const size = (tx) => Math.abs(tx.amount);
const SORTS = [['NEWEST', 'Newest first', (a, b) => b.at - a.at], ['OLDEST', 'Oldest first', (a, b) => a.at - b.at], highest(size), lowest(size)];

export default function Transactions() {
  const { notify } = useShell();
  const { accounts, transactions, loading, failed } = useBank();
  const { data: user } = useCurrentUserQuery();
  const [kind, setKind] = useState('');
  const [open, setOpen] = useState(null);
  const [choosing, setChoosing] = useState(false);
  const [preparing, setPreparing] = useState('');
  const [loadStatement] = useLazyAccountStatementQuery();
  const list = useRef(null);
  const { rows, total, tools, pager } = useList(transactions.filter((tx) => !kind || (kind === 'in' ? tx.amount > 0 : tx.amount < 0)), {
    textOf: (tx) => `${tx.title} ${tx.id} ${tx.type} ${tx.status} ${size(tx)}`, sorts: SORTS, about: kind,
  });
  const turn = (page) => {
    pager.onPage(page);
    list.current?.scrollToOffset({ offset: 0, animated: true });
  };

  const statement = async (format) => {
    setPreparing(format);
    try {
      const lines = [];
      let afterLineId;
      do {
        const page = await loadStatement({ accountNumber: accounts[0].number, afterLineId }).unwrap();
        lines.push(...page.content);
        afterLineId = page.nextAfterLineId;
      } while (afterLineId);
      if (lines.length) await shareStatement(lines, { accountNumber: accounts[0].number, customerName: user?.fullName, format });
      else notify('There is nothing on your statement yet.');
    } catch (failure) {
      notify(errorText(failure, 'The statement could not be made.'), 'error');
    } finally {
      setPreparing('');
      setChoosing(false);
    }
  };

  const top = (
    <View>
      <PageHeader title="Transaction history" description="Track every movement across your accounts.">
        <Button variant="secondary" icon={Download} title="Statement" disabled={!accounts.length} onPress={() => setChoosing(true)} />
      </PageHeader>
      {failed && <Notice style={{ marginBottom: 14 }}>Your transactions could not be loaded. Please try again.</Notice>}
      <ListTools {...tools} placeholder="Name, reference or amount" options={KINDS} value={kind} onChange={setKind} />
      <T size={12} color={c.slate[500]} style={{ marginBottom: 6 }}>{total} transaction{total === 1 ? '' : 's'}</T>
    </View>
  );

  return (
    <Screen scroll={false}>
      {(padding) => (
        <>
          <FlatList ref={list} data={rows} keyExtractor={(tx) => tx.key} contentContainerStyle={padding} keyboardShouldPersistTaps="handled" ListHeaderComponent={top} ListFooterComponent={<Pager {...pager} onPage={turn} />}
            renderItem={({ item, index }) => (
              <View style={{ backgroundColor: c.white, paddingHorizontal: 16, borderColor: c.slate[200], borderLeftWidth: 1, borderRightWidth: 1, borderTopWidth: 1, borderBottomWidth: index === rows.length - 1 ? 1 : 0,
                borderTopLeftRadius: index ? 0 : 16, borderTopRightRadius: index ? 0 : 16, borderBottomLeftRadius: index === rows.length - 1 ? 16 : 0, borderBottomRightRadius: index === rows.length - 1 ? 16 : 0 }}>
                <TransactionRow tx={item} showStatus onPress={() => setOpen(item)} />
              </View>
            )}
            ListEmptyComponent={<T color={c.slate[500]} style={{ textAlign: 'center', padding: 30 }}>{loading ? 'Loading…' : transactions.length ? 'No transaction matches.' : 'Nothing here yet.'}</T>} />
          {open && <TransactionDialog tx={open} onClose={() => setOpen(null)} />}
          {choosing && (
            <Dialog onClose={() => setChoosing(false)} locked={Boolean(preparing)}>
              <T accessibilityRole="header" size={17} w={700} style={{ paddingRight: 28 }}>Your statement</T>
              <T color={c.slate[500]} style={{ marginTop: 4, marginBottom: 16 }}>Choose the format. Then save the file or send it.</T>
              <View style={{ gap: 9 }}>
                <Button title="PDF, to read or print" loading={preparing === 'pdf'} loadingText="Preparing…" disabled={Boolean(preparing)} onPress={() => statement('pdf')} />
                <Button variant="secondary" title="CSV, for Excel or Sheets" loading={preparing === 'csv'} loadingText="Preparing…" disabled={Boolean(preparing)} onPress={() => statement('csv')} />
              </View>
            </Dialog>
          )}
        </>
      )}
    </Screen>
  );
}
