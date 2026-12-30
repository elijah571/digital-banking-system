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
  SupportTicketsPage,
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
  useAdminAuditQuery,
  useAdjustAccountMutation,
  useNotificationsQuery,
  useReadNotificationsMutation,
  useReadNotificationMutation,
  useDeleteNotificationMutation,
  useDeleteNotificationsMutation,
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
import { LastPayment, useLastPayment } from './components/payments/LastPayment';
import { DemoBanner } from './components/demo/DemoBanner';
import { DEMO, isSharedLogin } from './utils/demo';
import { NoticeModal } from './components/notifications/NoticeModal';
import { BlockedAccountPage, NoAccountPage, SharedLoginPapersPage } from './pages/customer/BlockedPages';
import { localTime } from './utils/time';
import { buildHistory } from './utils/activity';
import { hasPermission, isStaffUser, isSuperAdmin } from './utils/permissions';
import { homeView, roleOfHome, STAFF_HOMES, staffRole } from './utils/staffHomes';
import { setAccessToken, clearAuth } from './store/slices/authSlice';
import { pay } from './utils/lastPayment';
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
  'support-tickets',
  'approvals',
  'admin-accounts',
  'admin-transactions',
  'staff',
  ...Object.values(STAFF_HOMES).map((home) => home.view),
]);

const AUTH_VIEWS = new Set(['login', 'register', 'forgot-password', 'reset-password', 'verify-email']);

const EMPTY_TRANSFER = {
  type: 'Bank transfer', bank: '', bankCode: '', nameEnquiryRef: '', accountNumber: '', accountId: '', amount: '', recipientName: '', note: '',
};
const EMPTY_WITHDRAWAL = {
  accountId: '', bank: '', bankCode: '', accountNumber: '', amount: '', verified: false, recipient: '', nameEnquiryRef: '',
};

const NEEDS_ACCOUNT = new Set(['transfers', 'transfer-review', 'add-money', 'withdraw', 'kyc', 'account-upgrade']);
const MOVES_MONEY = new Set(['transfers', 'transfer-review', 'add-money', 'withdraw']);
// These pages have a send button. It stays away until the bank says what happened to the last payment.
const SENDS_MONEY = new Set(['transfers', 'transfer-review', 'withdraw']);
// These pages show something that was just typed or sent, so they make no sense after a reload or with the Back button.
const NOT_LATER = new Set(['transfer-review', 'transfer-status', 'verify']);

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
  'support-tickets': 'Support tickets',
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
  const [adminMode, setAdminMode] = useState(false);
  // True from a sign-in or a reload until we know who the user is, and so which page is theirs.
  const [landing, setLanding] = useState(false);
  // The page of the address (/#transactions), to open it again after a reload.
  const wantedView = useRef(restore && typeof window !== 'undefined' ? window.location.hash.slice(1) : '');
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [toast, setToast] = useState(null);

  // Global processing action banner state
  const [actionStatus, setActionStatus] = useState({
    status: 'idle', // 'idle' | 'loading' | 'success' | 'error'
    title: '',
    message: '',
  });

  const [transfer, setTransfer] = useState(EMPTY_TRANSFER);

  // What was just sent, for the status page. The form keeps its own state, so a withdrawal never shows an older transfer.
  const [sent, setSent] = useState(null);

  const [deposit, setDeposit] = useState({ accountId: '', amount: '' });
  const [withdrawal, setWithdrawal] = useState(EMPTY_WITHDRAWAL);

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

  const { data: bankRows = [] } = useBanksQuery(undefined, { skip: !hasSession });
  const { data: verificationStatus } = useVerificationStatusQuery(undefined, {
    // KYC status belongs to customer accounts; admins review the queue instead.
    // Wait for the profile query so an admin session never triggers this customer-only request.
    skip: !hasSession || !currentUser || isAdmin || !accountNumbers.length,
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
        // The customer who pays, and then where the money goes.
        name: adminAccounts.find((account) => account.accountNumber === payout.accountNumber)?.accountHolderName || `Account ${payout.accountNumber}`,
        bank: `${payout.destinationAccountName || 'Bank customer'} · ${
          bankRows.find((bank) => bank.code === payout.bankCode)?.name || payout.bankCode
        } · •••• ${payout.destinationAccountNumber?.slice(-4) || ''}`,
        amount: Number(payout.amount),
        risk: payout.state || payout.status || 'PENDING_APPROVAL',
        requested: localTime(payout.createdAt),
      }))
    );
  }, [payoutRows, adminAccounts, bankRows]);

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
    const wanted = wantedView.current;
    wantedView.current = '';
    const staffPage = ADMIN_VIEWS.has(wanted);
    const again = viewTitles[wanted] && !NOT_LATER.has(wanted) && (!staffPage || isSuperAdmin(currentUser));
    const first = again ? wanted : homeView(currentUser);
    setAdminMode(isAdmin && (staffPage || !again));
    setView(first);
    window.history.replaceState({ view: first }, '', `/#${first}`);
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
  const [markOneRead] = useReadNotificationMutation();
  const [deleteNotice] = useDeleteNotificationMutation();
  const [deleteNotices] = useDeleteNotificationsMutation();
  const [shownNotice, setShownNotice] = useState(null);
  const [ticketId, setTicketId] = useState(null);
  const newestNotice = useRef(null);
  useEffect(() => {
    if (!notices) return;
    const top = notices.items[0];
    if (newestNotice.current !== null && top && top.id > newestNotice.current) {
      const text = top.message.length > 140 ? `${top.message.slice(0, 140)}…` : top.message;
      notify(`${top.title}. ${text}`, top.kind === 'SECURITY' ? 'error' : 'success');
      dispatch(baseApi.util.invalidateTags(['Account', 'Transaction', 'Payout', 'Deposit', 'Withdrawal', 'Ticket']));
    }
    // Deleting the newest one must not make an older one look new.
    newestNotice.current = Math.max(newestNotice.current || 0, top?.id || 0);
  }, [notices, dispatch]);
  const readNotices = () => {
    if (notices?.unread && notices.items.length) markRead(notices.items[0].id);
  };
  const noticeFailed = () => notify('This did not work. Please try again.', 'error');
  const openNotice = (notice) => {
    setShownNotice(notice);
    if (!notice.read) markOneRead(notice.id);
  };
  const dropNotice = (notice) => {
    setShownNotice(null);
    deleteNotice(notice.id).unwrap().catch(noticeFailed);
  };
  // A link such as support/12 is a page and what to show on it.
  const followNotice = ({ link }) => {
    setShownNotice(null);
    setTicketId(Number(link.split('/')[1]) || null);
    if (isAdmin) setAdminMode(false);
    navigate('support');
  };

  const moveTo = (nextView) => {
    if (nextView !== view) {
      // A page such as "Review transfer" is replaced, so the Back button never opens it again.
      const change = NOT_LATER.has(view) ? 'replaceState' : 'pushState';
      window.history[change]({ view: nextView }, '', `/#${nextView}`);
    }
    setView(nextView);
    setMobileNavOpen(false);
    setOpenAccount(false);
  };

  // A payment without an answer. When the bank says that it has the payment, the page follows it.
  const [lastPayment, setLastPayment, closeLastPayment] = useLastPayment(currentUser && !isAdmin ? currentUser.id : undefined, (payment, answer) => {
    const isWithdrawal = payment.kind === 'withdrawal';
    setSent({
      ...payment,
      transactionId: String(answer.payoutId || answer.transactionId),
      status: 'PROCESSING',
      isPayout: !isWithdrawal && Boolean(answer.payoutId),
      isWithdrawal,
    });
    if (isWithdrawal) setWithdrawal(EMPTY_WITHDRAWAL);
    else setTransfer(EMPTY_TRANSFER);
    moveTo('transfer-status');
  });

  // A page that the person opens. The message of the last action belongs to the old page.
  const navigate = (nextView) => {
    setActionStatus({ status: 'idle', title: '', message: '' });
    moveTo(nextView);
  };

  // The Back and Forward buttons of the browser.
  useEffect(() => {
    if (!hasSession) return undefined;
    const onBack = (event) => {
      const previous = event.state?.view;
      if (!previous) return;
      const next = NOT_LATER.has(previous) ? 'transactions' : previous;
      if (next !== previous) window.history.replaceState({ view: next }, '', `/#${next}`);
      setModal(null);
      setOpenAccount(false);
      setMobileNavOpen(false);
      setActionStatus({ status: 'idle', title: '', message: '' });
      if (isAdmin) setAdminMode(ADMIN_VIEWS.has(next));
      setView(next);
    };
    window.addEventListener('popstate', onBack);
    return () => window.removeEventListener('popstate', onBack);
  }, [hasSession, isAdmin]);

  const signOut = async () => {
    window.history.replaceState(null, '', '/');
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

  const sendToBeneficiary = (beneficiary) => {
    setTransfer((old) => ({
      ...old,
      type: beneficiary.own ? 'Internal transfer' : 'Bank transfer',
      bank: beneficiary.own ? '' : beneficiary.bankName,
      bankCode: beneficiary.own ? '' : beneficiary.bankCode,
      accountNumber: beneficiary.accountNumber,
      recipientName: '',
      nameEnquiryRef: '',
      note: '',
    }));
    navigate('transfers');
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
    error: reason === 'Set a PIN first' ? 'You have no PIN yet. Set one first. We email you a code for it.' : reason,
  });

  // The answer to a payment was lost. The page asks the bank what happened, and offers no new payment until then.
  const askAbout = (payment) => {
    setModal(null);
    setActionStatus({ status: 'idle', title: '', message: '' });
    setLastPayment(payment);
  };

  const completeTransfer = async (pin = pinValue) => {
    const source = accounts.find((account) => account.id === transfer.accountId) || accounts[0];
    setActionStatus({
      status: 'loading',
      title: 'Processing transfer',
      message: `Sending ${transfer.amount} NGN to ${transfer.recipientName}...`,
    });
    setActionBusy(true);
    const about = {
      kind: 'transfer',
      amount: toAmountString(transfer.amount),
      recipientName: transfer.recipientName,
      bank: transfer.type === 'Bank transfer' ? transfer.bank : 'Eli‑Pay',
      note: transfer.note,
    };

    try {
      const result = await pay(currentUser.id, submitTransferRequest, {
        senderAccountNumber: source.number,
        receiverAccountNumber: transfer.accountNumber,
        // Send a fixed decimal string, consistent with deposit/withdrawal.
        amount: toAmountString(transfer.amount),
        description: transfer.note || `Transfer to ${transfer.recipientName}`,
        type: 'TRANSFER',
        pin,
        ...(transfer.type === 'Bank transfer' ? { bankCode: transfer.bankCode } : {}),
        nameEnquiryRef: transfer.nameEnquiryRef,
      }, about);

      const id = result.transactionId || result.id || result.payoutId;
      setSent({
        ...about,
        transactionId: String(id || ''),
        status: result.status || 'PROCESSING',
        isPayout: Boolean(result.payoutId),
        isWithdrawal: false,
        sentAt: new Date().toISOString(),
      });
      setTransfer(EMPTY_TRANSFER);
      setModal(null);

      setActionStatus({
        status: 'success',
        title: 'Transfer initiated',
        message: 'Your transfer is being processed by the ledger engine.',
      });
      notify('Transfer submitted successfully.', 'success');
      moveTo(result.status === 'PENDING_VERIFICATION' ? 'verify' : 'transfer-status');
    } catch (failure) {
      if (failure.unanswered) return askAbout(failure.unanswered);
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
    const about = {
      kind: 'withdrawal',
      amount: toAmountString(withdrawal.amount),
      recipientName: withdrawal.recipient,
      bank: withdrawal.bank,
      note: 'Customer withdrawal',
    };

    try {
      const result = await pay(currentUser.id, submitWithdrawalRequest, {
        accountNumber: source.number,
        amount: toAmountString(withdrawal.amount),
        bankCode: withdrawal.bankCode,
        destinationAccountNumber: withdrawal.accountNumber,
        nameEnquiryRef: withdrawal.nameEnquiryRef,
        narration: 'Customer withdrawal',
        pin,
      }, about);

      setPayouts((old) => [result, ...old]);
      setSent({
        ...about,
        transactionId: String(result.payoutId),
        status: result.status,
        isPayout: false,
        isWithdrawal: true,
        recipientName: result.destinationAccountName,
        sentAt: new Date().toISOString(),
      });
      setWithdrawal(EMPTY_WITHDRAWAL);
      setModal(null);

      setActionStatus({
        status: 'success',
        title: 'Withdrawal submitted',
        message: 'Your payout request is being cleared.',
      });
      notify('Withdrawal request submitted.', 'success');
      moveTo('transfer-status');
    } catch (failure) {
      if (failure.unanswered) return askAbout(failure.unanswered);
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

  const createAccount = async (type, openingBalance, phone) => {
    setActionStatus({
      status: 'loading',
      title: 'Opening new account',
      message: `Generating NUBAN account and setting up ${type.toLowerCase()} ledger...`,
    });

    try {
      await openAccountRequest({
        accountHolderName: currentUser?.fullName,   // the bank uses the name of the login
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
    if (accountsReady && !accountRows.length && NEEDS_ACCOUNT.has(view)) return <NoAccountPage setView={navigate} />;
    if (accounts.length && accounts.every((account) => account.status !== 'ACTIVE') && MOVES_MONEY.has(view)) return <BlockedAccountPage />;
    if (isSharedLogin(currentUser?.email) && (view === 'kyc' || view === 'account-upgrade')) return <SharedLoginPapersPage />;
    const homeRole = roleOfHome(view);
    if (homeRole && homeRole !== 'ROLE_SUPER_ADMIN') {
      // A super admin may open every team page. Others see their own.
      const role = isSuperAdmin(currentUser) ? homeRole : staffRole(currentUser);
      return <StaffHomePage key={role} role={role} currentUser={currentUser} setView={navigate} />;
    }
    switch (view) {
      case 'accounts':
        return (
          <AccountsPage
            accounts={accounts}
            setView={navigate}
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
            onBack={() => navigate('transfers')}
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
            bankOptions={bankRows.filter((bank) => !bank.own)}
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
            accounts={accounts}
            onSelect={(tx) => setModal({ kind: 'transaction', transaction: tx })}
          />
        );
      case 'beneficiaries':
        return (
          <BeneficiariesPage
            banks={bankRows}
            showToast={notify}
            onSend={sendToBeneficiary}
          />
        );
      case 'notifications':
        return <NotificationsPage notices={notices} failed={noticesFailed} onReadAll={readNotices} onOpen={openNotice} onDelete={dropNotice}
          onDeleteAll={() => deleteNotices(notices.items[0].id).unwrap().catch(noticeFailed)} currentUser={currentUser} />;
      case 'verify':
        return (
          <VerifyTransferPage
            email={currentUser?.email}
            transfer={sent || {}}
            isLoading={verifyState.isLoading}
            onComplete={async (code) => {
              try {
                await verifyTransferRequest({
                  transactionId: sent?.transactionId,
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
            onBack={() => navigate('transfer-status')}
          />
        );
      case 'transfer-status':
        return <TransferStatusPage transfer={sent || {}} setView={navigate} />;
      case 'settings':
        return <SettingsPage setView={navigate} currentUser={currentUser} />;
      case 'security':
        return <SecurityPage showToast={notify} currentUser={currentUser} accounts={accounts} />;
      case 'account-open':
        return (
          <OpenAccountPage
            onCancel={() => navigate('accounts')}
            onCreate={createAccount}
            isLoading={openAccountState.isLoading}
          />
        );
      case 'support':
        return <SupportPage setView={navigate} showToast={notify} ticketId={ticketId} setTicketId={setTicketId} />;
      case 'ops-dashboard':
        return (
          <OpsDashboardPage
            setView={navigate}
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
      case 'support-tickets':
        return <SupportTicketsPage showToast={notify} currentUser={currentUser} />;
      case 'approvals':
        return <ApprovalsPage showToast={notify} currentUser={currentUser} />;
      case 'admin-accounts':
        return <AccountsAdminPage showToast={notify} currentUser={currentUser} />;
      case 'admin-transactions':
        return <TransactionsAdminPage currentUser={currentUser} />;
      case 'staff':
        return <StaffPage showToast={notify} currentUser={currentUser} setView={navigate} />;
      default:
        return (
          <OverviewPage
            accountsReady={accountsReady}
            accounts={accounts}
            transactions={transactions}
            activity={activity}
            setView={navigate}
          />
        );
    }
  })();

  const unreadCount = notices?.unread || 0;

  return (
    <div className="min-h-screen bg-canvas xl:flex">
      <Sidebar
        view={view}
        setView={navigate}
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
          setView={navigate}
          onMenu={() => setMobileNavOpen(true)}
          adminMode={adminMode}
          unreadCount={unreadCount}
          notices={notices?.items}
          onReadNotices={readNotices}
          onOpenNotice={openNotice}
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
            <>
              {lastPayment && (view === 'overview' || SENDS_MONEY.has(view)) && (
                <LastPayment payment={lastPayment} onClose={closeLastPayment} onTransactions={() => navigate('transactions')} />
              )}
              {!(lastPayment && SENDS_MONEY.has(view)) && screen}
            </>
          )}

          <Footer />
        </main>
      </div>

      {/* Floating Toast Notification */}
      <Toast toast={toast} onClose={() => setToast(null)} />

      {shownNotice && (
        <NoticeModal notice={shownNotice} onClose={() => setShownNotice(null)} onDelete={dropNotice} onFollow={followNotice} />
      )}

      {/* PIN Confirmation Modal */}
      {modal?.kind === 'pin' && (
        <PinModal
          isOpen={true}
          onSetPin={() => { setModal(null); navigate('security'); }}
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
          onSetPin={() => { setModal(null); navigate('security'); }}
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
