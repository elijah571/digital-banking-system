import React from 'react';

export function DemoBanner() {
  return (
    <p role="note" className="bg-brand px-4 py-2 text-center text-xs font-semibold text-ink">
      Demo project by a developer: not a real bank, and no real money.{' '}
      <a className="underline" href="https://github.com/elijah571/digital-banking-system" target="_blank" rel="noreferrer">
        See the code
      </a>
    </p>
  );
}

export default DemoBanner;
