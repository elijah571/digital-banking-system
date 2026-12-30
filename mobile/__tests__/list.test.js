import { arrange, highest, named } from '../src/utils/useList';

const people = Array.from({ length: 23 }, (_, i) => ({ name: `Person ${String(i + 1).padStart(2, '0')}`, amount: i }));
const compare = named((row) => row.name)[2];
const show = (rows, more) => {
  const list = arrange(rows, { textOf: (row) => row.name, compare, text: '', page: 0, size: 10, ...more });
  return { ...list, names: list.rows.map((row) => row.name.slice(-2)) };
};

test('a list is cut into pages, and a page that is gone becomes the last one', () => {
  expect(show(people).names).toHaveLength(10);
  expect(show(people, { page: 2 }).names).toEqual(['21', '22', '23']);
  expect(show(people.slice(0, 15), { page: 2 })).toMatchObject({ page: 1, total: 15, names: ['11', '12', '13', '14', '15'] });
  expect(show([])).toMatchObject({ page: 0, total: 0, names: [] });
});

test('search needs every word, and sorting does not change the list that came in', () => {
  expect(show(people, { text: ' 0  PERSON ' }).total).toBe(11);
  expect(show(people, { text: 'nobody' }).total).toBe(0);
  expect(show(people, { compare: highest((row) => row.amount)[2] }).names[0]).toBe('23');
  expect(people[0].name).toBe('Person 01');
});
