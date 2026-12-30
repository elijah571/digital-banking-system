import { exceedsBalance, isValidAmount, money, toAmountString } from '../src/utils/money';
import { openDeposit } from '../src/utils/payment';
import { receiptHtml, statementCsv, statementHtml } from '../src/utils/statement';

let mockCount = 0;
jest.mock('expo-secure-store', () => ({}));
jest.mock('expo-crypto', () => ({ randomUUID: () => `key-${++mockCount}` }));
jest.mock('expo-file-system', () => ({}));
jest.mock('expo-print', () => ({}));
jest.mock('expo-sharing', () => ({}));

test('money is written with the naira sign, commas and kobo', () => {
  expect(money(0)).toBe('₦0.00');
  expect(money(999)).toBe('₦999.00');
  expect(money('1813500')).toBe('₦1,813,500.00');
  expect(money(-1234.5)).toBe('-₦1,234.50');
});

test('amounts are compared in kobo', () => {
  expect(toAmountString('1,500.5')).toBe('1500.50');
  expect(isValidAmount('0')).toBe(false);
  expect(isValidAmount('12a')).toBe(false);
  expect(exceedsBalance('0.3', 0.3)).toBe(false);
  expect(exceedsBalance('100.01', 100)).toBe(true);
});

describe('openDeposit', () => {
  const body = { amount: '2000.00', accountNumber: '1' };
  const sender = (...answers) => {
    const keys = [];
    const send = ({ idempotencyKey }) => {
      keys.push(idempotencyKey);
      const next = answers.shift();
      return { unwrap: () => (next.error ? Promise.reject(next.error) : Promise.resolve(next)) };
    };
    return { send, keys };
  };

  test.each([['FETCH_ERROR'], [500], [409]])('after %s the same deposit keeps its key', async (status) => {
    const { send, keys } = sender({ error: { status } }, { id: 1 });
    await expect(openDeposit(send, body)).rejects.toMatchObject({ status });
    await openDeposit(send, body);
    expect(keys[0]).toBe(keys[1]);
  });

  test('a clear "no", a success and another amount all get a new key', async () => {
    const { send, keys } = sender({ error: { status: 403 } }, { id: 1 }, { id: 2 }, { error: { status: 'FETCH_ERROR' } }, { id: 3 });
    await expect(openDeposit(send, body)).rejects.toMatchObject({ status: 403 });
    await openDeposit(send, body);
    await openDeposit(send, body);
    await expect(openDeposit(send, body)).rejects.toMatchObject({ status: 'FETCH_ERROR' });
    await openDeposit(send, { ...body, amount: '3000.00' });
    expect(new Set(keys).size).toBe(5);
  });
});

test('a statement cell cannot become a spreadsheet formula', () => {
  const csv = statementCsv([{ lineId: 1, entryType: 'TRANSFER_HOLD', reference: '=HYPERLINK("x")', direction: 'DEBIT', amount: '5.00', runningBalance: '10.00', createdAt: '2026-12-29T10:00:00Z' }]);
  expect(csv.split('\n')[1]).toContain('"Transfer sent","\'=HYPERLINK(""x"")","","5.00","10.00"');
});

test('the PDF of a statement has the totals, and a description cannot put code into it', () => {
  const line = (direction, amount, runningBalance, reference) => ({ createdAt: '2026-12-30T10:00:00', entryType: 'TRANSFER_HOLD', direction, amount, runningBalance, reference });
  const html = statementHtml([line('CREDIT', '100.10', '100.10', '<img src=x>'), line('CREDIT', '0.20', '100.30', 'b'), line('DEBIT', '50.00', '50.30', 'c')],
    { accountNumber: '0123456789', customerName: 'Ọlá & Sons' });
  expect(html).toContain('₦100.30</b>');
  expect(html).toContain('Ọlá &#38; Sons');
  expect(html).not.toContain('<img');
  expect(receiptHtml('₦5.00', [['Payment', '<script>x</script>']])).not.toContain('<script');
});
