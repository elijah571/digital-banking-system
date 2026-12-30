import { useEffect, useRef, useState } from 'react';
import { errorText } from '../store/api';

const NUMBER_LENGTH = 10;

/**
 * Asks the bank who has an account as soon as the bank and all ten digits are there, so nobody types a name.
 *
 * @param check  gets nothing and gives { accountName, nameEnquiryRef }, or fails
 * @param done  true when this account was already checked, for example after "Back"
 * @param onFound  gets the answer. An answer about an account that was changed in the meantime is dropped.
 */
export function useAccountCheck({ bankCode, accountNumber, done, check, onFound }) {
  const [state, setState] = useState({ about: '', loading: false, error: '' });
  const about = bankCode && accountNumber?.length === NUMBER_LENGTH ? `${bankCode} ${accountNumber}` : '';
  const newest = useRef('');
  newest.current = about;

  const run = async () => {
    if (!about) return;
    setState({ about, loading: true, error: '' });
    let error = '';
    try {
      const found = await check();
      if (newest.current !== about) return;
      if (found?.accountName) onFound(found);
      else error = 'We could not check this account. Please try again.';
    } catch (failure) {
      error = errorText(failure, 'We could not check this account. Please try again.');
    }
    if (newest.current === about) setState({ about, loading: false, error });
  };

  // Once for each account. After a failure the person decides, because the bank counts the checks.
  const asked = useRef('');
  useEffect(() => {
    if (!about) asked.current = '';
    if (!about || done || asked.current === about) return;
    asked.current = about;
    run();
  });

  const mine = state.about === about;
  return { ready: Boolean(about), loading: mine && state.loading, error: mine ? state.error : '', retry: run };
}
