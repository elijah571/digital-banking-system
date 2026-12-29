import { exceedsBalance, isValidAmount, money, toAmountString } from '../src/utils/money';
import { pay } from '../src/utils/payment';
import { statementCsv } from '../src/utils/statement';

let mockCount = 0;
jest.mock('expo-crypto', () => ({ randomUUID: () => `key-${++mockCount}` }));
jest.mock('expo-file-system', () => ({}));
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

describe('pay', () => {
  const body = { amount: '2000.00', receiverAccountNumber: '1', pin: '1234' };
  const sender = (...answers) => {
    const keys = [];
    const send = ({ idempotencyKey }) => {
      keys.push(idempotencyKey);
      const next = answers.shift();
      return { unwrap: () => (next.error ? Promise.reject(next.error) : Promise.resolve(next)) };
    };
    return { send, keys };
  };

  test.each([['FETCH_ERROR'], [500], [409]])('after %s the same payment keeps its key', async (status) => {
    const { send, keys } = sender({ error: { status } }, { id: 1 });
    await expect(pay(send, body)).rejects.toMatchObject({ unknown: true });
    await pay(send, { ...body, pin: '4321' });
    expect(keys[0]).toBe(keys[1]);
  });

  test('a clear "no", a success and another amount all get a new key', async () => {
    const { send, keys } = sender({ error: { status: 403 } }, { id: 1 }, { id: 2 }, { error: { status: 'FETCH_ERROR' } }, { id: 3 });
    await expect(pay(send, body)).rejects.not.toHaveProperty('unknown');
    await pay(send, body);
    await pay(send, body);
    await expect(pay(send, body)).rejects.toHaveProperty('unknown');
    await pay(send, { ...body, amount: '3000.00' });
    expect(new Set(keys).size).toBe(5);
  });
});

test('a statement cell cannot become a spreadsheet formula', () => {
  const csv = statementCsv([{ lineId: 1, entryType: 'TRANSFER_HOLD', reference: '=HYPERLINK("x")', direction: 'DEBIT', amount: '5.00', runningBalance: '10.00', createdAt: '2026-12-29T10:00:00Z' }]);
  expect(csv.split('\n')[1]).toContain('"Transfer sent","\'=HYPERLINK(""x"")","","5.00","10.00"');
});
