import React, { useState } from 'react';
import { Eye, EyeOff } from 'lucide-react';

export function Field({
  label,
  hint,
  error,
  className = '',
  as,
  inputClassName = '',
  children,
  required = false,
  ...inputProps
}) {
  const [revealed, setRevealed] = useState(false);
  const isPassword = inputProps.type === 'password';
  // Toggling the eye swaps a password input to a plain text input so the value
  // becomes visible; toggling again hides it. The field's value is never changed.
  const resolvedType = isPassword && revealed ? 'text' : inputProps.type;

  const baseClass = (extra = '') =>
    `form-control ${error ? 'border-rose-300 ring-rose-200' : ''} ${extra} ${inputClassName}`;

  let control;
  if (as === 'select') {
    control = (
      <select {...inputProps} required={required} className={baseClass()}>
        {children}
      </select>
    );
  } else if (as === 'textarea') {
    control = <textarea {...inputProps} required={required} className={baseClass('min-h-24 resize-y')} />;
  } else if (isPassword) {
    control = (
      <div className="relative">
        <input {...inputProps} type={resolvedType} required={required} className={baseClass('pr-11')} />
        <button
          type="button"
          tabIndex={-1}
          onClick={() => setRevealed((v) => !v)}
          aria-label={revealed ? 'Hide password' : 'Show password'}
          aria-pressed={revealed}
          className="absolute inset-y-0 right-0 flex items-center px-3 text-slate-400 transition hover:text-slate-600"
        >
          {revealed ? <EyeOff size={18} /> : <Eye size={18} />}
        </button>
      </div>
    );
  } else {
    control = <input {...inputProps} required={required} className={baseClass()} />;
  }

  return (
    <label className={`block ${className}`}>
      {label && (
        <span className="mb-2 block text-[13px] font-semibold text-slate-700">
          {label} {required && <span className="text-rose-600">*</span>}
        </span>
      )}
      {control}
      {hint && !error && <span className="mt-1.5 block text-xs text-slate-400">{hint}</span>}
      {error && <span role="alert" className="mt-1.5 block text-xs font-medium text-rose-600">{error}</span>}
    </label>
  );
}

export default Field;
