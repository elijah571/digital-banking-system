/** One page of a search in the whole bank: its rows, and how many rows match in all. */
export const onePage = (rows, meta) => ({ rows, total: Number(meta?.response?.headers.get('X-Total-Count') ?? rows.length) });
