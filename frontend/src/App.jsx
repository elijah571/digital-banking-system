import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useDispatch, useSelector } from 'react-redux';
import {
  Sidebar,
  TopBar,
  Footer,
  Toast,
  ActionFeedbackBanner,
  PinModal,
  WithdrawalModal,
  TransactionDetailsModal,
} from './components';
import {
  OverviewPage,
  AccountsPage,
  OpenAccountPage,
  TransfersPage,
  TransferReviewPage,
  VerifyTransferPage,
  TransferStatusPage,
  AddMoneyPage,
  WithdrawPage,
  IdentityVerificationPage,
  AccountUpgradePage,
  TransactionsPage,
  BeneficiariesPage,
  NotificationsPage,
  SettingsPage,
  SecurityPage,
  SupportPage,
  OpsDashboardPage,
  PayoutsPage,
  RiskAlertsPage,
  AuditLogPage,
  CustomersPage,
  ReconciliationPage,
  KycReviewsPage,
  ApprovalsPage,
  StaffHomePage,
  AccountsAdminPage,
  TransactionsAdminPage,
  StaffPage,
  AuthPage,
} from './pages';
import {
  baseApi,
  refreshSession,
  useAccountStatementQuery,
  useAdminAuditQuery,
  useAdjustAccountMutation,
  useNotificationsQuery,
  useReadNotificationsMutation,
  useAllAccountsQuery,
  useAllTransactionsQuery,
  useApprovePayoutMutation,
  useBanksQuery,
  useBlockAccountMutation,
  useCreateDepositMutation,
  useCreateWithdrawalMutation,
  useCurrentUserQuery,
  useLogoutMutation,
  useMyAccountsQuery,
  useNameEnquiryMutation,
  useOpenAccountMutation,
  usePendingPayoutsQuery,
  useReconciliationQuery,
  useRejectPayoutMutation,
  useTransactionHistoryQuery,
  useAccountActivityQuery,
  useTransferMutation,
  useUpdateUserMutation,
  useUsersQuery,
  useVerificationStatusQuery,
  useVerifyTransferMutation,
} from './store/api';
import { DemoBanner } from './components/demo/DemoBanner';
import { DEMO } from './utils/demo';
import { localTime } from './utils/time';
import { buildHistory } from './utils/activity';
import { hasPermission, isStaffUser, isSuperAdmin } from './utils/permissions';
import { homeView, roleOfHome, STAFF_HOMES, staffRole } from './utils/staffHomes';
import { setAccessToken, clearAuth } from './store/slices/authSlice';
import { exceedsBalance, isValidAmount, toAmountString } from './utils/money';

// Admin-only views. A non-admin landing on these is redirected to overview.
const ADMIN_VIEWS = new Set([
  'ops-dashboard',
  'payouts',
  'risk-alerts',
  'audit-log',
  'customers',
  'reconciliation',
  'kyc-reviews',
  'approvals',
  'admin-accounts',
  'admin-transactions',
  'staff',
  ...Object.values(STAFF_HOMES).map((home) => home.view),
]);

const AUTH_VIEWS = new Set(['login', 'register', 'forgot-password', 'reset-password', 'verify-email']);

const viewTitles = {
  overview: 'Overview',
  accounts: 'My accounts',
  transfers: 'Transfers',
  'transfer-review': 'Review transfer',
  'add-money': 'Add money',
  withdraw: 'Withdraw',
  kyc: 'Identity verification',
  'account-upgrade': 'Upgrade account',
  transactions: 'Transactions',
  verify: 'Verify transfer',
  'transfer-status': 'Transfer status',
  settings: 'Settings',
  security: 'Security',
  'account-open': 'Open an account',
  support: 'Help & support',
  beneficiaries: 'Beneficiaries',
  notifications: 'Notifications',
  payouts: 'Payout queue',
  'ops-dashboard': 'Operations overview',
  'risk-alerts': 'Risk alerts',
  'audit-log': 'Audit log',
  customers: 'Customers',
  reconciliation: 'Reconciliation',
  'kyc-reviews': 'KYC review',
  approvals: 'Approvals',
  'admin-accounts': 'Accounts',
  'admin-transactions': 'Transactions',
  staff: 'Staff',
  ...Object.fromEntries(Object.values(STAFF_HOMES).map((home) => [home.view, home.title])),
};

// A new session gets a new Session component. So everything the last person loaded or typed is gone, and the next person on the
// same computer never sees it.
function App() {
  const [session, setSession] = useState(0);
  return (
    <>
      {DEMO && <DemoBanner />}
      <Session key={session} restore={session === 0} onEnd={() => setSession((number) => number + 1)} />
    </>
  );
}

// `restore` is true only when the page loads: then an earlier sign-in may still be valid.
function Session({ restore, onEnd }) {
  const dispatch = useDispatch();
  // Access token + auth lifecycle live in memory (Redux), never localStorage.
  const accessToken = useSelector((state) => state.auth.accessToken);
  const authStatus = useSelector((state) => state.auth.status);
  const [authInitializing, setAuthInitializing] = useState(
    restore && (typeof window === 'undefined' || window.location.pathname !== '/reset-password')
  );

  const [view, setView] = useState(() =>
    restore && typeof window !== 'undefined' && window.location.pathname === '/reset-password'
      ? 'reset-password'
      : restore && typeof window !== 'undefined' && window.location.pathname === '/register'
      ? 'register'
      : 'login'
  );

  const [accounts, setAccounts] = useState([]);
  const [payouts, setPayouts] = useState([]);
  const [beneficiaries, setBeneficiaries] = useState([]);
  const [adminMode, setAdminMode] = useState(false);
  // True from a sign-in or a reload until we know who the user is, and so which page is theirs.
  const [landing, setLanding] = useState(false);
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [toast, setToast] = useState(null);

  // Global processing action banner state
  const [actionStatus, setActionStatus] = useState({
    status: 'idle', // 'idle' | 'loading' | 'success' | 'error'
    title: '',
    message: '',
  });

  const [transfer, setTransfer] = useState({
    type: 'Bank transfer',
    bank: '',
    bankCode: '',
    nameEnquiryRef: '',
    accountNumber: '',
    accountId: '',
    amount: '',
    recipientName: '',
    note: '',
    transactionId: '',
  });

  // What was just sent, for the status page. The form keeps its own state, so a withdrawal never shows an older transfer.
  const [sent, setSent] = useState(null);

  const [deposit, setDeposit] = useState({ accountId: '', amount: '' });
  const [withdrawal, setWithdrawal] = useState({
    accountId: '',
    bank: '',
    bankCode: '',
    accountNumber: '',
    amount: '',
    verified: false,
    recipient: '',
    nameEnquiryRef: '',
  });

  const [openAccount, setOpenAccount] = useState(false);
  const [modal, setModal] = useState(null);
  const [kycStatus, setKycStatus] = useState('Not started');
  const [upgradeStatus, setUpgradeStatus] = useState('Not started');
  const [pinValue, setPinValue] = useState('');
  const [activeDeposit, setActiveDeposit] = useState(null);
  const [actionBusy, setActionBusy] = useState(false);

  const hasSession = Boolean(accessToken);

  // RTK Query API connections
  const { data: currentUser, isError: currentUserFailed } = useCurrentUserQuery(undefined, {
    skip: !hasSession,
  });
  const isAdmin = isStaffUser(currentUser);

  const { data: accountRows = [], isSuccess: accountsReady } = useMyAccountsQuery(undefined, {
    skip: !hasSession,
  });

  const primaryAccountNumber = accounts[0]?.number;
  const accountNumbers = useMemo(() => accountRows.map((account) => account.accountNumber), [accountRows]);
  const { data: transactionRows } = useTransactionHistoryQuery(accountNumbers, {
    skip: !hasSession || !accountNumbers.length,
  });
  // The visitor of the demo knows nobody, so the page offers Bola's account.
  const [demoRecipient, setDemoRecipient] = useState();
  useEffect(() => {
    if (!DEMO || !hasSession) return;
    fetch('/demo/people').then((response) => response.json()).then((people) => setDemoRecipient(people.bola)).catch(() => {});
  }, [hasSession]);
  const { data: activity } = useAccountActivityQuery(undefined, { skip: !hasSession || !accountNumbers.length });
  const transactions = useMemo(
    () => buildHistory(transactionRows, activity?.movements, accountNumbers),
    [transactionRows, activity, accountNumbers]
  );

  const { data: statementData } = useAccountStatementQuery(
    { accountNumber: primaryAccountNumber, size: 200 },
    { skip: !hasSession || !primaryAccountNumber }
  );

  const { data: bankRows = [] } = useBanksQuery(undefined, { skip: !hasSession });
  const { data: verificationStatus } = useVerificationStatusQuery(undefined, {
    // KYC status belongs to customer accounts; admins review the queue instead.
    // Wait for the profile query so an admin session never triggers this customer-only request.
    skip: !hasSession || !currentUser || isAdmin,
  });

  // Admin RTK Query connections
  const { data: reconciliationData } = useReconciliationQuery(undefined, {
    skip: !hasSession || !adminMode || !hasPermission(currentUser, 'reconciliation.read'),
  });
  const { data: auditData, isError: auditFailed } = useAdminAuditQuery(
    { limit: 100 },
    { skip: !hasSession || !adminMode || view !== 'audit-log' || !hasPermission(currentUser, 'audit.logs.read') }
  );
  const { data: adminUsers = [] } = useUsersQuery(undefined, {
    skip: !hasSession || !adminMode || !hasPermission(currentUser, 'customers.read'),
  });
  const { data: adminAccounts = [] } = useAllAccountsQuery(undefined, {
    skip: !hasSession || !adminMode || !hasPermission(currentUser, 'accounts.read'),
  });
  const { data: adminTransactions = [] } = useAllTransactionsQuery(undefined, {
    skip: !hasSession || !adminMode || !hasPermission(currentUser, 'transactions.read'),
  });
  const { data: payoutRows = [], refetch: refetchPayouts, isFetching: payoutsFetching } = usePendingPayoutsQuery(
    { state: 'PENDING_APPROVAL' },
    { skip: !hasSession || !adminMode || !hasPermission(currentUser, 'payouts.read') }
  );

  // Mutations
  const [openAccountRequest, openAccountState] = useOpenAccountMutation();
  const [submitTransferRequest, transferState] = useTransferMutation();
  const [verifyTransferRequest, verifyState] = useVerifyTransferMutation();
  const [submitDepositRequest, depositState] = useCreateDepositMutation();
  const [submitWithdrawalRequest, withdrawalState] = useCreateWithdrawalMutation();
  const [logoutRequest] = useLogoutMutation();
  const [nameEnquiryRequest] = useNameEnquiryMutation();
  const [blockAccountRequest] = useBlockAccountMutation();
  const [adjustAccountRequest] = useAdjustAccountMutation();
  const [updateUserRequest] = useUpdateUserMutation();
  const [approvePayoutRequest] = useApprovePayoutMutation();
  const [rejectPayoutRequest] = useRejectPayoutMutation();

  useEffect(() => {
    if (!accountRows.length) return;
    setAccounts(
      accountRows.map((account) => ({
        id: account.id,
        number: account.accountNumber,
        name: account.accountType === 'CURRENT' ? 'Everyday account' : 'Savings account',
        lastFour: account.accountNumber.slice(-4),
        type: account.accountType,
        balance: Number(account.balance || 0),
        status: account.status,
        accent: 'gold',
      }))
    );
  }, [accountRows]);

  useEffect(() => {
    if (!payoutRows.length) {
      setPayouts((current) => (current.length ? [] : current));
      return;
    }
    setPayouts(
      payoutRows.map((payout) => ({
        id: String(payout.payoutId),
        payoutId: payout.payoutId,
        name: payout.destinationAccountName || 'Bank customer',
        bank: `${payout.bankCode} · ${payout.destinationAccountNumber?.slice(-4) || ''}`,
        amount: Number(payout.amount),
        risk: payout.state || payout.status || 'PENDING_APPROVAL',
        requested: payout.createdAt ? localTime(payout.createdAt) : payout.state || 'Pending approval',
      }))
    );
  }, [payoutRows]);

  // On app load, attempt a silent /auth/refresh to restore the session from the
  // HttpOnly refresh_token cookie. No localStorage involved. On the
  // reset-password route we skip this entirely.
  useEffect(() => {
    if (!restore || (typeof window !== 'undefined' && window.location.pathname === '/reset-password')) {
      return;
    }
    let cancelled = false;
    (async () => {
      try {
        const accessToken = await refreshSession();
        if (cancelled) return;
        if (accessToken) {
          dispatch(setAccessToken(accessToken));
          setView('overview');
          setLanding(true);
        } else {
          dispatch(clearAuth());
        }
      } finally {
        if (!cancelled) setAuthInitializing(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [dispatch, restore]);

  useEffect(() => {
    if (currentUserFailed) {
      // Session is no longer valid — clear in-memory auth and route to login.
      dispatch(clearAuth());
      dispatch(baseApi.util.resetApiState());
      onEnd();
    }
  }, [currentUserFailed, dispatch, onEnd]);

  // The login ended by itself, for example because it could not be renewed. Do not leave the old page on the screen.
  useEffect(() => {
    if (authStatus === 'unauthenticated' && !authInitializing && !AUTH_VIEWS.has(view)) {
      dispatch(baseApi.util.resetApiState());
      onEnd();
    }
  }, [authStatus, authInitializing, view, dispatch, onEnd]);

  // Staff start on their own page, customers on the overview. The role comes from the backend.
  useEffect(() => {
    if (!landing || !currentUser) return;
    setAdminMode(isAdmin);
    setView(homeView(currentUser));
    setLanding(false);
  }, [landing, currentUser, isAdmin]);

  useEffect(() => {
    if (!isAdmin && adminMode) {
      setAdminMode(false);
      setView('overview');
    }
  }, [isAdmin, adminMode]);

  // Admin route guard: once the authenticated user profile has loaded, redirect
  // any non-admin who is on an admin-only view back to overview. Role is derived
  // from the backend-authenticated user (currentUser), never a localStorage flag.
  useEffect(() => {
    if (!hasSession || !currentUser) return;
    if (ADMIN_VIEWS.has(view) && !isAdmin) {
      setView('overview');
      setAdminMode(false);
    }
  }, [view, isAdmin, currentUser, hasSession]);

  useEffect(() => {
    if (verificationStatus?.identityStatus) {
      setKycStatus(verificationStatus.identityStatus);
    }
    if (verificationStatus?.accountUpgradeStatus) {
      setUpgradeStatus(verificationStatus.accountUpgradeStatus);
    }
  }, [verificationStatus]);

  const notify = (message, type = 'info') => {
    setToast({ message, type });
  };

  // The bell. New messages also show for a moment on the page, and then the balances load again.
  const { data: notices, isError: noticesFailed } = useNotificationsQuery(undefined, {
    skip: !hasSession,
    pollingInterval: 10000,
    skipPollingIfUnfocused: true,
  });
  const [markRead] = useReadNotificationsMutation();
  const newestNotice = useRef(null);
  useEffect(() => {
    if (!notices) return;
    const top = notices.items[0];
    if (newestNotice.current !== null && top && top.id > newestNotice.current) {
      notify(`${top.title}. ${top.message}`, top.kind === 'SECURITY' ? 'error' : 'success');
      dispatch(baseApi.util.invalidateTags(['Account', 'Transaction', 'Payout', 'Deposit', 'Withdrawal']));
    }
    newestNotice.current = top?.id || 0;
  }, [notices, dispatch]);
  const readNotices = () => {
    if (notices?.unread && notices.items.length) markRead(notices.items[0].id);
  };

  const moveTo = (nextView) => {
    setView(nextView);
    setMobileNavOpen(false);
    setOpenAccount(false);
  };

  const signOut = async () => {
    try {
      // No body: backend reads the HttpOnly refresh cookie and clears it.
      // CSRF header + credentials are attached by baseApi.
      await logoutRequest().unwrap();
    } catch {
      // Local sign-out proceeds regardless
    }
    dispatch(clearAuth());
    dispatch(baseApi.util.resetApiState());
    onEnd();
  };

  const addBeneficiary = (beneficiary) => {
    const duplicate = beneficiaries.some(
      (saved) =>
        saved.bank === beneficiary.bank && saved.accountNumber === beneficiary.accountNumber
    );
    if (duplicate) {
      notify('This bank account is already saved as a beneficiary.', 'error');
      return false;
    }
    setBeneficiaries((old) => [
      ...old,
      { ...beneficiary, name: beneficiary.name.trim(), id: `ben-${Date.now()}` },
    ]);
    notify('Beneficiary saved successfully.', 'success');
    return true;
  };

  const removeBeneficiary = (beneficiary) => {
    setBeneficiaries((old) => old.filter((saved) => saved.id !== beneficiary.id));
    notify(`${beneficiary.name} removed from your beneficiaries.`, 'info');
  };

  const sendToBeneficiary = (beneficiary) => {
    const bank = bankRows.find((row) => row.name === beneficiary.bank);
    setTransfer((old) => ({
      ...old,
      type: bank?.own ? 'Internal transfer' : 'Bank transfer',
      bank: bank && !bank.own ? bank.name : '',
      bankCode: bank && !bank.own ? bank.code : '',
      accountNumber: beneficiary.accountNumber,
      recipientName: '',
      nameEnquiryRef: '',
      note: '',
    }));
    moveTo('transfers');
  };

  const submitTransfer = (event) => {
    event.preventDefault();
    if (!transfer.recipientName) {
      notify('Verify the recipient account before continuing.', 'error');
      return;
    }
    if (!isValidAmount(transfer.amount)) {
      notify('Enter a valid transfer amount.', 'error');
      return;
    }
    const source = accounts.find((account) => account.id === transfer.accountId) || accounts[0];
    // UX hint only — the backend is authoritative on available balance.
    if (exceedsBalance(transfer.amount, source?.balance || 0)) {
      notify('The amount is greater than your available balance.', 'error');
      return;
    }
    moveTo('transfer-review');
  };

  // The PIN box covers the page, so the reason must also be inside the box.
  const showPinError = (reason) => setModal((old) => old && {
    ...old,
    error: reason === 'Set a PIN first' ? 'You have no PIN yet. Set one in Settings, Security & PIN.' : reason,
  });

  const completeTransfer = async (pin = pinValue) => {
    const source = accounts.find((account) => account.id === transfer.accountId) || accounts[0];
    setActionStatus({
      status: 'loading',
      title: 'Processing transfer',
      message: `Sending ${transfer.amount} NGN to ${transfer.recipientName}...`,
    });
    setActionBusy(true);

    try {
      const result = await submitTransferRequest({
        idempotencyKey: crypto.randomUUID(),
        body: {
          senderAccountNumber: source.number,
          receiverAccountNumber: transfer.accountNumber,
          // Send a fixed decimal string, consistent with deposit/withdrawal.
          amount: toAmountString(transfer.amount),
          description: transfer.note || `Transfer to ${transfer.recipientName}`,
          type: 'TRANSFER',
          pin,
          ...(transfer.type === 'Bank transfer'
            ? { bankCode: transfer.bankCode }
            : {}),
          nameEnquiryRef: transfer.nameEnquiryRef,
        },
      }).unwrap();

      const id = result.transactionId || result.id || result.payoutId;
      setTransfer((old) => ({
        ...old,
        transactionId: String(id || ''),
        status: result.status || 'PROCESSING',
        isWithdrawal: false,
        isPayout: Boolean(result.payoutId),
      }));
      setSent({
        transactionId: String(id || ''),
        status: result.status || 'PROCESSING',
        isPayout: Boolean(result.payoutId),
        isWithdrawal: false,
        amount: toAmountString(transfer.amount),
        recipientName: transfer.recipientName,
        accountNumber: transfer.accountNumber,
        bank: transfer.type === 'Bank transfer' ? transfer.bank : 'Eli‑Pay',
        note: transfer.note,
        sentAt: new Date().toISOString(),
      });
      setModal(null);

      setActionStatus({
        status: 'success',
        title: 'Transfer initiated',
        message: 'Your transfer is being processed by the ledger engine.',
      });
      notify('Transfer submitted successfully.', 'success');
      moveTo(result.status === 'PENDING_VERIFICATION' ? 'verify' : 'transfer-status');
    } catch (failure) {
      const errorMsg =
        failure?.data?.detail || failure?.data?.message || 'Transfer could not be submitted. Please check your PIN and try again.';
      setActionStatus({
        status: 'error',
        title: 'Transfer failed',
        message: errorMsg,
      });
      notify(errorMsg, 'error');
      showPinError(errorMsg);
    } finally {
      // Clear the PIN regardless of success/failure.
      setPinValue('');
      setActionBusy(false);
    }
  };

  const submitDeposit = async (event) => {
    event.preventDefault();
    if (!isValidAmount(deposit.amount)) return notify('Enter a valid deposit amount.', 'error');
    const account = accounts.find((item) => item.id === deposit.accountId) || accounts[0];

    setActionStatus({
      status: 'loading',
      title: 'Preparing deposit',
      message: 'Creating payment intent with secure card processor...',
    });

    try {
      const result = await submitDepositRequest({
        idempotencyKey: crypto.randomUUID(),
        body: { accountNumber: account.number, amount: toAmountString(deposit.amount) },
      }).unwrap();

      setActiveDeposit(result);
      setActionStatus({
        status: 'success',
        title: 'Deposit order ready',
        message: 'Complete the secure card payment below to credit your account.',
      });
      notify('Deposit order initialized. Enter your card details below.', 'info');
    } catch (failure) {
      const err = failure?.data?.detail || failure?.data?.message || 'Deposit could not be started.';
      setActionStatus({
        status: 'error',
        title: 'Deposit error',
        message: err,
      });
      notify(err, 'error');
    }
  };

  const submitWithdrawal = (event) => {
    event.preventDefault();
    if (!withdrawal.verified) {
      notify('Verify the destination account before continuing.', 'error');
      return;
    }
    if (!isValidAmount(withdrawal.amount)) {
      notify('Enter a valid withdrawal amount.', 'error');
      return;
    }
    const source = accounts.find((account) => account.id === withdrawal.accountId) || accounts[0];
    // UX hint only — the backend is authoritative on available balance.
    if (exceedsBalance(withdrawal.amount, source?.balance || 0)) {
      notify('The amount is greater than your available balance.', 'error');
      return;
    }
    setPinValue('');
    setModal({ kind: 'withdrawal', amount: Number(withdrawal.amount) });
  };

  const confirmWithdrawal = async (pin = pinValue) => {
    const source = accounts.find((item) => item.id === withdrawal.accountId) || accounts[0];
    setActionStatus({
      status: 'loading',
      title: 'Authorizing withdrawal',
      message: 'Posting debit and submitting outbound clearing request...',
    });
    setActionBusy(true);

    try {
      const result = await submitWithdrawalRequest({
        idempotencyKey: crypto.randomUUID(),
        body: {
          accountNumber: source.number,
          amount: toAmountString(withdrawal.amount),
          bankCode: withdrawal.bankCode,
          destinationAccountNumber: withdrawal.accountNumber,
          nameEnquiryRef: withdrawal.nameEnquiryRef,
          narration: 'Customer withdrawal',
          pin,
        },
      }).unwrap();

      setPayouts((old) => [result, ...old]);
      setSent({
        transactionId: String(result.payoutId),
        status: result.status,
        isPayout: false,
        isWithdrawal: true,
        amount: toAmountString(withdrawal.amount),
        recipientName: result.destinationAccountName,
        accountNumber: withdrawal.accountNumber,
        bank: withdrawal.bank,
        note: 'Customer withdrawal',
        sentAt: new Date().toISOString(),
      });
      setModal(null);

      setActionStatus({
        status: 'success',
        title: 'Withdrawal submitted',
        message: 'Your payout request is being cleared.',
      });
      notify('Withdrawal request submitted.', 'success');
      moveTo('transfer-status');
    } catch (failure) {
      const err = failure?.data?.detail || failure?.data?.message || 'Withdrawal could not be submitted.';
      setActionStatus({
        status: 'error',
        title: 'Withdrawal failed',
        message: err,
      });
      notify(err, 'error');
      showPinError(err);
    } finally {
      // Clear the PIN regardless of success/failure.
      setPinValue('');
      setActionBusy(false);
    }
  };

  const decidePayout = async (payout, status, reason) => {
    setActionStatus({
      status: 'loading',
      title: `Processing payout ${status.toLowerCase()}`,
      message: `Recording operations decision on payout ${payout.id}...`,
    });

    try {
      if (status === 'Approved') {
        await approvePayoutRequest({ id: payout.payoutId }).unwrap();
      } else {
        await rejectPayoutRequest({
          id: payout.payoutId,
          reason: reason || 'Rejected by operations review',
        }).unwrap();
      }
      setActionStatus({
        status: 'success',
        title: `Payout ${status.toLowerCase()}`,
        message: `Payout ${payout.id} was marked as ${status.toLowerCase()}.`,
      });
      notify(`Payout ${payout.id} was ${status.toLowerCase()}.`, 'success');
    } catch (failure) {
      const err = failure?.data?.detail || failure?.data?.message || 'The payout decision could not be saved.';
      setActionStatus({
        status: 'error',
        title: 'Decision failed',
        message: err,
      });
      notify(err, 'error');
    }
  };

  const adjustAccount = async (account, action, amount, reason) => {
    setActionStatus({
      status: 'loading',
      title: 'Sending adjustment request',
      message: `Requesting ${action} of ₦${amount} for account ending ${account.accountNumber.slice(-4)}...`,
    });

    try {
      await adjustAccountRequest({
        accountNumber: account.accountNumber,
        action,
        amount,
        reason,
        idempotencyKey: crypto.randomUUID(),
      }).unwrap();

      setActionStatus({
        status: 'success',
        title: 'Waiting for approval',
        message: 'No money has moved yet. Another admin must approve this adjustment.',
      });
      notify(`Adjustment sent for approval, for account ending ${account.accountNumber.slice(-4)}.`, 'success');
    } catch (failure) {
      const err = failure?.data?.detail || failure?.data?.message || 'The adjustment could not be recorded.';
      setActionStatus({
        status: 'error',
        title: 'Adjustment error',
        message: err,
      });
      notify(err, 'error');
      throw failure;
    }
  };

  const setUserEnabled = async (user, enabled) => {
    try {
      const result = await updateUserRequest({ id: user.id, body: { enabled } }).unwrap();
      notify(
        result?.status === 'PENDING'
          ? `Nothing changed yet. Another super admin must approve access for ${user.fullName}.`
          : `${user.fullName} was ${enabled ? 'enabled' : 'disabled'}.`,
        'success'
      );
    } catch (failure) {
      const err = failure?.data?.detail || 'User status could not be updated.';
      notify(err, 'error');
      throw failure;
    }
  };

  const setUserRole = async (user, role) => {
    try {
      const result = await updateUserRequest({ id: user.id, body: { role } }).unwrap();
      notify(
        result?.status === 'PENDING'
          ? `Nothing changed yet. Another super admin must approve the new role for ${user.fullName}.`
          : `${user.fullName}'s access role was updated.`,
        'success'
      );
    } catch (failure) {
      const err = failure?.data?.detail || 'The user role could not be updated.';
      notify(err, 'error');
      throw failure;
    }
  };

  const createAccount = async (type, openingBalance, accountHolderName, phone) => {
    setActionStatus({
      status: 'loading',
      title: 'Opening new account',
      message: `Generating NUBAN account and setting up ${type.toLowerCase()} ledger...`,
    });

    try {
      await openAccountRequest({
        accountHolderName,
        phone,
        accountType: type.toUpperCase(),
        initialDeposit: openingBalance,
      }).unwrap();

      setOpenAccount(false);
      setActionStatus({
        status: 'success',
        title: 'Account created',
        message: 'Your new digital bank account is active.',
      });
      notify('Your account has been opened.', 'success');
      moveTo('accounts');
    } catch (failure) {
      const err = failure?.data?.detail || failure?.data?.message || 'Account could not be opened.';
      setActionStatus({
        status: 'error',
        title: 'Account creation failed',
        message: err,
      });
      notify(err, 'error');
    }
  };

  const isAuthView = AUTH_VIEWS.has(view);

  // While the silent refresh is in flight we don't yet know if there's a session.
  // Show a loading screen (unless we're already on a public auth view) so we
  // neither flash the login page for authenticated users nor the app shell for
  // anonymous ones.
  if (authInitializing && !isAuthView) {
    return (
      <div className="grid min-h-screen place-items-center bg-canvas">
        <div className="flex flex-col items-center gap-3 text-slate-500">
          <div className="h-8 w-8 animate-spin rounded-full border-2 border-slate-200 border-t-gold-800" />
          <p className="text-xs font-semibold uppercase tracking-[0.15em]">Restoring your session…</p>
        </div>
      </div>
    );
  }

  // Auth pages router
  if (isAuthView) {
    return (
      <AuthPage
        view={view}
        setView={setView}
        onSignIn={() => {
          setLanding(true);
          moveTo('overview');
        }}
      />
    );
  }

  if (landing) {
    return (
      <div className="grid min-h-screen place-items-center bg-canvas" role="status">
        <p className="text-xs font-semibold uppercase tracking-[0.15em] text-slate-500">Opening your page…</p>
      </div>
    );
  }

  // Admin route guard (render-time): block admin views until we have confirmed
  // the authenticated user is an admin. Prevents any flash of admin UI while the
  // backend profile is still loading, and for non-admins the effect above
  // redirects to overview.
  if (ADMIN_VIEWS.has(view)) {
    if (!currentUser) {
      return (
        <div className="grid min-h-screen place-items-center bg-canvas">
          <div className="flex flex-col items-center gap-3 text-slate-500">
            <div className="h-8 w-8 animate-spin rounded-full border-2 border-slate-200 border-t-gold-800" />
            <p className="text-xs font-semibold uppercase tracking-[0.15em]">Checking access…</p>
          </div>
        </div>
      );
    }
    if (!isAdmin) {
      // Non-admin: redirect handled by the guard effect; render nothing meaningful here.
      return (
        <div className="grid min-h-screen place-items-center bg-canvas">
          <p className="text-xs font-semibold text-slate-500">Redirecting…</p>
        </div>
      );
    }
  }

  // Active Screen Rendering
  const screen = (() => {
    const homeRole = roleOfHome(view);
    if (homeRole && homeRole !== 'ROLE_SUPER_ADMIN') {
      // A super admin may open every team page. Others see their own.
      const role = isSuperAdmin(currentUser) ? homeRole : staffRole(currentUser);
      return <StaffHomePage key={role} role={role} currentUser={currentUser} setView={moveTo} />;
    }
    switch (view) {
      case 'accounts':
        return (
          <AccountsPage
            accounts={accounts}
            setView={moveTo}
            setOpenAccount={setOpenAccount}
            currentUser={currentUser}
          />
        );
      case 'transfers':
        return (
          <TransfersPage
            accounts={accounts}
            transfer={transfer}
            setTransfer={setTransfer}
            onSubmit={submitTransfer}
            demoRecipient={accountNumbers.includes(demoRecipient) ? undefined : demoRecipient}
            bankOptions={bankRows.filter((bank) => !bank.own)}
            onEnquiry={async () => {
              const result = await nameEnquiryRequest({
                bankCode:
                  transfer.type === 'Internal transfer' ? bankRows.find((bank) => bank.own)?.code : transfer.bankCode,
                accountNumber: transfer.accountNumber,
              }).unwrap();
              setTransfer((old) => ({
                ...old,
                recipientName: result.accountName,
                nameEnquiryRef: result.nameEnquiryRef,
              }));
              return result;
            }}
          />
        );
      case 'transfer-review':
        return (
          <TransferReviewPage
            transfer={transfer}
            accounts={accounts}
            onConfirm={() => setModal({ kind: 'pin' })}
            onBack={() => moveTo('transfers')}
            isLoading={actionBusy}
          />
        );
      case 'add-money':
        return (
          <AddMoneyPage
            accounts={accounts}
            deposit={deposit}
            setDeposit={setDeposit}
            onSubmit={submitDeposit}
            activeDeposit={activeDeposit}
            onClearDeposit={() => setActiveDeposit(null)}
            isLoading={depositState.isLoading}
          />
        );
      case 'withdraw':
        return (
          <WithdrawPage
            accounts={accounts}
            withdrawal={withdrawal}
            setWithdrawal={setWithdrawal}
            onSubmit={submitWithdrawal}
            bankOptions={bankRows}
            onEnquiry={async () => {
              const result = await nameEnquiryRequest({
                bankCode: withdrawal.bankCode,
                accountNumber: withdrawal.accountNumber,
              }).unwrap();
              setWithdrawal((old) => ({
                ...old,
                recipient: result.accountName,
                nameEnquiryRef: result.nameEnquiryRef,
              }));
              return result;
            }}
          />
        );
      case 'kyc':
        return (
          <IdentityVerificationPage
            status={kycStatus}
            setStatus={setKycStatus}
            showToast={notify}
          />
        );
      case 'account-upgrade':
        return (
          <AccountUpgradePage
            status={upgradeStatus}
            setStatus={setUpgradeStatus}
            showToast={notify}
          />
        );
      case 'transactions':
        return (
          <TransactionsPage
            transactions={transactions}
            setView={moveTo}
            statement={statementData}
            onSelect={(tx) => setModal({ kind: 'transaction', transaction: tx })}
          />
        );
      case 'beneficiaries':
        return (
          <BeneficiariesPage
            beneficiaries={beneficiaries}
            onAdd={addBeneficiary}
            onRemove={removeBeneficiary}
            onSend={sendToBeneficiary}
          />
        );
      case 'notifications':
        return <NotificationsPage notices={notices} failed={noticesFailed} onRead={readNotices} currentUser={currentUser} />;
      case 'verify':
        return (
          <VerifyTransferPage
            email={currentUser?.email}
            transfer={sent || transfer}
            isLoading={verifyState.isLoading}
            onComplete={async (code) => {
              try {
                await verifyTransferRequest({
                  transactionId: (sent || transfer).transactionId,
                  otp: code,
                }).unwrap();
                moveTo('transfer-status');
              } catch (failure) {
                notify(
                  failure?.data?.detail || 'That verification code was not accepted.',
                  'error'
                );
              }
            }}
            onBack={() => moveTo('transfer-status')}
          />
        );
      case 'transfer-status':
        return <TransferStatusPage transfer={sent || transfer} setView={moveTo} />;
      case 'settings':
        return <SettingsPage setView={moveTo} currentUser={currentUser} />;
      case 'security':
        return <SecurityPage showToast={notify} currentUser={currentUser} accounts={accounts} />;
      case 'account-open':
        return (
          <OpenAccountPage
            onCancel={() => moveTo('accounts')}
            onCreate={createAccount}
            isLoading={openAccountState.isLoading}
          />
        );
      case 'support':
        return <SupportPage setView={moveTo} />;
      case 'ops-dashboard':
        return (
          <OpsDashboardPage
            setView={moveTo}
            currentUser={currentUser}
            payouts={payouts}
            users={adminUsers}
            accounts={adminAccounts}
            transactions={adminTransactions}
            reconciliation={reconciliationData}
          />
        );
      case 'payouts':
        return (
          <PayoutsPage
            payouts={payouts}
            onDecision={decidePayout}
            onRefresh={refetchPayouts}
            isRefreshing={payoutsFetching}
            canDecide={hasPermission(currentUser, 'payouts.approve')}
            canRead={hasPermission(currentUser, 'payouts.read')}
            currentUser={currentUser}
          />
        );
      case 'risk-alerts':
        return <RiskAlertsPage showToast={notify} currentUser={currentUser} />;
      case 'audit-log':
        return <AuditLogPage entries={auditData?.entries || []} failed={auditFailed} />;
      case 'customers':
        return (
          <CustomersPage
            users={adminUsers}
            accounts={adminAccounts}
            currentUser={currentUser}
            onAdjust={adjustAccount}
            onUserStatus={setUserEnabled}
            onRoleChange={setUserRole}
            onBlock={async (account) => {
              try {
                await blockAccountRequest(account.accountNumber).unwrap();
                notify(
                  `Account ending in ${account.accountNumber.slice(-4)} has been blocked.`,
                  'success'
                );
              } catch (failure) {
                notify(
                  failure?.data?.detail || 'Account could not be blocked.',
                  'error'
                );
              }
            }}
          />
        );
      case 'reconciliation':
        return <ReconciliationPage data={reconciliationData} />;
      case 'kyc-reviews':
        return <KycReviewsPage showToast={notify} currentUser={currentUser} />;
      case 'approvals':
        return <ApprovalsPage showToast={notify} currentUser={currentUser} />;
      case 'admin-accounts':
        return <AccountsAdminPage showToast={notify} currentUser={currentUser} />;
      case 'admin-transactions':
        return <TransactionsAdminPage currentUser={currentUser} />;
      case 'staff':
        return <StaffPage showToast={notify} currentUser={currentUser} setView={moveTo} />;
      default:
        return (
          <OverviewPage
            accountsReady={accountsReady}
            accounts={accounts}
            transactions={transactions}
            activity={activity}
            setView={moveTo}
          />
        );
    }
  })();

  const unreadCount = notices?.unread || 0;

  return (
    <div className="min-h-screen bg-canvas xl:flex">
      <Sidebar
        view={view}
        setView={moveTo}
        adminMode={adminMode}
        setAdminMode={setAdminMode}
        open={mobileNavOpen}
        onClose={() => setMobileNavOpen(false)}
        unreadCount={unreadCount}
        currentUser={currentUser}
        isAdmin={isAdmin}
        onLogout={signOut}
      />

      <div className="min-w-0 flex-1">
        <TopBar
          setView={moveTo}
          onMenu={() => setMobileNavOpen(true)}
          adminMode={adminMode}
          unreadCount={unreadCount}
          notices={notices?.items}
          onReadNotices={readNotices}
          currentUser={currentUser}
        />

        <main className="mx-auto max-w-[1500px] px-4 py-6 sm:px-7 sm:py-8 lg:px-9">
          {viewTitles[view] && (
            <div className="mb-3 hidden text-[10px] font-semibold uppercase tracking-[0.13em] text-slate-400 sm:block">
              {adminMode ? 'Operations' : 'Workspace'}{' '}
              <span className="mx-1 text-slate-300">/</span>{' '}
              <span className="text-slate-500">{viewTitles[view]}</span>
            </div>
          )}

          {/* Action Processing Lifecycle Banner */}
          <ActionFeedbackBanner
            actionStatus={actionStatus}
            onDismiss={() => setActionStatus({ status: 'idle', title: '', message: '' })}
          />

          {openAccount ? (
            <OpenAccountPage
              onCancel={() => setOpenAccount(false)}
              onCreate={createAccount}
              isLoading={openAccountState.isLoading}
            />
          ) : (
            screen
          )}

          <Footer />
        </main>
      </div>

      {/* Floating Toast Notification */}
      <Toast toast={toast} onClose={() => setToast(null)} />

      {/* PIN Confirmation Modal */}
      {modal?.kind === 'pin' && (
        <PinModal
          isOpen={true}
          onClose={() => setModal(null)}
          onConfirm={(pin) => completeTransfer(pin)}
          error={modal.error}
          isLoading={actionBusy || transferState.isLoading}
        />
      )}

      {/* Withdrawal Confirmation Modal */}
      {modal?.kind === 'withdrawal' && (
        <WithdrawalModal
          isOpen={true}
          onClose={() => setModal(null)}
          withdrawal={withdrawal}
          amount={modal.amount}
          onConfirm={(pin) => confirmWithdrawal(pin)}
          error={modal.error}
          isLoading={actionBusy || withdrawalState.isLoading}
        />
      )}

      {/* Transaction Details Modal */}
      {modal?.kind === 'transaction' && (
        <TransactionDetailsModal
          isOpen={true}
          onClose={() => setModal(null)}
          transaction={modal.transaction}
        />
      )}
    </div>
  );
}

export default App;
