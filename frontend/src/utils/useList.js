import { useEffect, useMemo, useState } from 'react';

export const PAGE_SIZE = 10;

const byTime = (field) => (a, b) => String(b[field] || '').localeCompare(String(a[field] || ''));
const byText = (get) => (a, b) => String(get(a) ?? '').localeCompare(String(get(b) ?? ''), undefined, { sensitivity: 'base' });
const byNumber = (get) => (a, b) => Number(get(b)) - Number(get(a));
const turned = (compare) => (a, b) => compare(b, a);

/** The ways to sort that most lists have: [key, label, compare]. */
export const newest = (field) => ['NEWEST', 'Newest first', byTime(field)];
export const oldest = (field) => ['OLDEST', 'Oldest first', turned(byTime(field))];
export const named = (get) => ['NAME', 'Name A to Z', byText(get)];
export const highest = (get) => ['HIGHEST', 'Highest amount', byNumber(get)];
export const lowest = (get) => ['LOWEST', 'Lowest amount', turned(byNumber(get))];

/** Every word that was typed must be in the row. A page that is not there any more becomes the last one. */
export function arrange(rows, { textOf, compare, text, page, size }) {
  const words = text.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const found = rows
    .filter((row) => {
      const inside = textOf(row).toLowerCase();
      return words.every((word) => inside.includes(word));
    })
    .sort(compare);
  const current = Math.min(page, Math.max(0, Math.ceil(found.length / size) - 1));
  return { rows: found.slice(current * size, (current + 1) * size), total: found.length, page: current };
}

/**
 * Search, sort and pages for a list that is already loaded.
 *
 * @param rows  the rows, already filtered by status or kind
 * @param textOf  what the search looks in
 * @param sorts  the ways to sort; the first one is used at the start
 * @param about  another filter, such as the chosen status. When it changes, the list starts at page one again.
 */
export function useList(rows, { textOf, sorts, about = '', size = PAGE_SIZE }) {
  const [text, setText] = useState('');
  const [sort, setSort] = useState(sorts[0][0]);
  const [page, setPage] = useState(0);
  useEffect(() => setPage(0), [text, sort, about]);

  const compare = sorts.find(([key]) => key === sort)[2];
  const { rows: shown, total, page: current } = arrange(rows, { textOf, compare, text, page, size });
  return {
    rows: shown,
    total,
    tools: { text, onText: setText, sorts, sort, onSort: setSort },
    pager: { page: current, size, total, onPage: setPage },
  };
}

/**
 * The same for a long list that the server searches. {@code params} goes to the query, and {@code pager(total)} to the page buttons.
 */
export function useServerList({ sorts, about = '', size = 20 }) {
  const [text, setText] = useState('');
  const [wanted, setWanted] = useState('');
  const [sort, setSort] = useState(sorts[0][0]);
  const [page, setPage] = useState(0);
  // Not a call for every letter.
  useEffect(() => {
    const timer = setTimeout(() => setWanted(text.trim()), 300);
    return () => clearTimeout(timer);
  }, [text]);
  // Started again during the render, so the old page number is never sent with the new words.
  const key = `${wanted}|${sort}|${about}`;
  const [last, setLast] = useState(key);
  if (last !== key) {
    setLast(key);
    setPage(0);
  }
  const params = useMemo(() => ({ page: last === key ? page : 0, limit: size, sort, ...(wanted ? { q: wanted } : {}) }), [last, key, page, size, sort, wanted]);
  return {
    params,
    tools: { text, onText: setText, sorts, sort, onSort: setSort },
    pager: (total = 0) => ({ page, size, total, onPage: setPage }),
  };
}
