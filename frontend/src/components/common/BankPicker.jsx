import React, { useEffect, useId, useRef, useState } from 'react';
import PropTypes from 'prop-types';
import { Check, ChevronDown, Search } from 'lucide-react';

/** Choose a bank by typing a part of its name. Works with the keyboard: arrows, Enter and Escape. */
export function BankPicker({ label, banks, value, onChange, disabled = false, required = false }) {
  const [open, setOpen] = useState(false);
  const [text, setText] = useState('');
  const [active, setActive] = useState(0);
  const box = useRef(null);
  const list = useRef(null);
  const id = useId();
  const chosen = banks.find((bank) => bank.code === value);
  const words = text.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const found = banks.filter((bank) => words.every((word) => bank.name.toLowerCase().includes(word)));

  useEffect(() => {
    list.current?.querySelector('[data-active="true"]')?.scrollIntoView({ block: 'nearest' });
  }, [active, open]);

  const close = () => {
    setOpen(false);
    setText('');
  };
  const show = () => {
    if (disabled || open) return;
    setActive(Math.max(0, banks.findIndex((bank) => bank.code === value)));
    setOpen(true);
  };
  const choose = (bank) => {
    if (bank.code !== value) onChange(bank);
    close();
  };
  const onKeyDown = (event) => {
    if (event.key === 'Escape' && open) {
      event.stopPropagation();
      close();
    } else if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault();
      if (!open) return show();
      const step = event.key === 'ArrowDown' ? 1 : -1;
      setActive((old) => Math.max(0, Math.min(found.length - 1, old + step)));
    } else if (event.key === 'Enter' && open) {
      event.preventDefault();
      if (found[active]) choose(found[active]);
    }
    return undefined;
  };

  return (
    <div ref={box} className="relative" onBlur={(event) => { if (!box.current?.contains(event.relatedTarget)) close(); }}>
      <label htmlFor={`${id}-input`} className="mb-2 block text-[13px] font-semibold text-slate-700">
        {label} {required && <span className="text-rose-600">*</span>}
      </label>
      <div className="relative">
        {open && <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />}
        <input
          id={`${id}-input`}
          role="combobox"
          aria-expanded={open}
          aria-controls={`${id}-list`}
          aria-autocomplete="list"
          aria-activedescendant={open && found[active] ? `${id}-${found[active].code}` : undefined}
          autoComplete="off"
          className={`form-control pr-10 ${open ? 'pl-9' : ''}`}
          placeholder={open ? chosen?.name || 'Type the name of the bank' : 'Search for a bank'}
          value={open ? text : chosen?.name || ''}
          onChange={(event) => { show(); setText(event.target.value); setActive(0); }}
          onFocus={show}
          onClick={show}
          onKeyDown={onKeyDown}
          disabled={disabled}
          required={required}
        />
        <ChevronDown size={16} className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-slate-400" />
      </div>
      {open && (
        <ul ref={list} id={`${id}-list`} role="listbox" aria-label={label}
          className="absolute z-30 mt-1 max-h-64 w-full overflow-y-auto rounded-xl border border-slate-200 bg-white p-1 shadow-lg">
          {found.map((bank, index) => (
            <li key={bank.code} id={`${id}-${bank.code}`} role="option" aria-selected={bank.code === value} data-active={index === active}
              onMouseDown={(event) => event.preventDefault()} onClick={() => choose(bank)} onMouseMove={() => setActive(index)}
              className={`flex min-h-10 cursor-pointer items-center justify-between gap-3 rounded-lg px-3 text-[13px] text-ink ${index === active ? 'bg-slate-100' : ''}`}>
              {bank.name} {bank.code === value && <Check size={15} className="shrink-0 text-gold-800" />}
            </li>
          ))}
          {found.length === 0 && <li className="px-3 py-4 text-center text-xs text-slate-500">No bank has this name</li>}
        </ul>
      )}
    </div>
  );
}

BankPicker.propTypes = {
  label: PropTypes.string.isRequired,
  banks: PropTypes.array.isRequired,
  value: PropTypes.string,
  onChange: PropTypes.func.isRequired,
  disabled: PropTypes.bool,
  required: PropTypes.bool,
};

export default BankPicker;
