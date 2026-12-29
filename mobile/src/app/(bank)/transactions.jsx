import { useMemo, useState } from 'react';
import { FlatList, Pressable, View } from 'react-native';
import { Download, Search } from 'lucide-react-native';
import { errorText, useLazyAccountStatementQuery } from '../../store/api';
import { c } from '../../theme';
import { TransactionDialog, TransactionRow, useBank } from '../../ui/bank';
import { Button, Field, Notice, PageHeader, T } from '../../ui/kit';
import { Screen, useShell } from '../../ui/shell';
import { shareStatement } from '../../utils/statement';

const FILTERS = ['All activity', 'Money in', 'Money out'];

export default function Transactions() {
  const { notify } = useShell();
  const { accounts, transactions, loading, failed } = useBank();
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState(FILTERS[0]);
  const [open, setOpen] = useState(null);
  const [loadStatement, { isFetching }] = useLazyAccountStatementQuery();

  const rows = useMemo(() => {
    const text = query.trim().toLowerCase();
    return transactions.filter((tx) =>
      `${tx.title} ${tx.id} ${tx.type}`.toLowerCase().includes(text) && (filter === FILTERS[0] || (filter === 'Money in' ? tx.amount > 0 : tx.amount < 0)));
  }, [transactions, query, filter]);

  const statement = async () => {
    try {
      const lines = [];
      let afterLineId;
      do {
        const page = await loadStatement({ accountNumber: accounts[0].number, afterLineId }).unwrap();
        lines.push(...page.content);
        afterLineId = page.nextAfterLineId;
      } while (afterLineId);
      if (!lines.length) return notify('There is nothing on your statement yet.');
      await shareStatement(lines, accounts[0].number);
    } catch (failure) {
      notify(errorText(failure, 'The statement could not be made.'), 'error');
    }
  };

  const top = (
    <View>
      <PageHeader title="Transaction history" description="Track every movement across your accounts.">
        <Button variant="secondary" icon={Download} title="Share statement" loading={isFetching} loadingText="Preparing…" disabled={!accounts.length} onPress={statement} />
      </PageHeader>
      {failed && <Notice style={{ marginBottom: 14 }}>Your transactions could not be loaded. Please try again.</Notice>}
      <View style={{ flexDirection: 'row', borderRadius: 12, borderWidth: 1, borderColor: c.slate[200], backgroundColor: c.white, padding: 4, marginBottom: 12 }}>
        {FILTERS.map((name) => (
          <Pressable key={name} accessibilityRole="button" accessibilityState={{ selected: filter === name }} onPress={() => setFilter(name)}
            style={{ flex: 1, minHeight: 38, borderRadius: 9, alignItems: 'center', justifyContent: 'center', backgroundColor: filter === name ? c.brand : c.white }}>
            <T size={12.5} w={600} color={filter === name ? c.ink : c.slate[500]}>{name}</T>
          </Pressable>
        ))}
      </View>
      <View style={{ marginBottom: 12 }}>
        <Field accessibilityLabel="Search activity" placeholder="Search activity..." value={query} onChangeText={setQuery} inputStyle={{ paddingLeft: 40 }} autoCorrect={false} />
        <Search size={16} color={c.slate[400]} style={{ position: 'absolute', left: 14, top: 16 }} />
      </View>
      <T size={12} color={c.slate[500]} style={{ marginBottom: 6 }}>{rows.length} matching record{rows.length === 1 ? '' : 's'}</T>
    </View>
  );

  return (
    <Screen scroll={false}>
      {(padding) => (
        <>
          <FlatList data={rows} keyExtractor={(tx) => tx.key} contentContainerStyle={padding} keyboardShouldPersistTaps="handled" ListHeaderComponent={top}
            renderItem={({ item, index }) => (
              <View style={{ backgroundColor: c.white, paddingHorizontal: 16, borderColor: c.slate[200], borderLeftWidth: 1, borderRightWidth: 1, borderTopWidth: 1, borderBottomWidth: index === rows.length - 1 ? 1 : 0,
                borderTopLeftRadius: index ? 0 : 16, borderTopRightRadius: index ? 0 : 16, borderBottomLeftRadius: index === rows.length - 1 ? 16 : 0, borderBottomRightRadius: index === rows.length - 1 ? 16 : 0 }}>
                <TransactionRow tx={item} showStatus onPress={() => setOpen(item)} />
              </View>
            )}
            ListEmptyComponent={<T color={c.slate[500]} style={{ textAlign: 'center', padding: 30 }}>{loading ? 'Loading…' : query ? 'Nothing matches your search.' : 'Nothing here yet.'}</T>} />
          {open && <TransactionDialog tx={open} onClose={() => setOpen(null)} />}
        </>
      )}
    </Screen>
  );
}
