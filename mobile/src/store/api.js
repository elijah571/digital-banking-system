import { createApi } from '@reduxjs/toolkit/query/react';
import { randomUUID } from 'expo-crypto';
import { NetworkError, refreshSession, request } from '../session';
import { signedIn, signedOut } from './auth';

async function send(args, accessToken) {
  const { url, method = 'GET', params, body, headers } = typeof args === 'string' ? { url: args } : args;
  const query = params
    ? `?${Object.entries(params)
        .filter(([, value]) => value !== undefined && value !== null)
        .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(value)}`)
        .join('&')}`
    : '';
  try {
    const answer = await request(`${url}${query}`, {
      method,
      headers: {
        Accept: 'application/json',
        'X-Request-Id': randomUUID(),
        ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
        ...(body ? { 'Content-Type': 'application/json' } : {}),
        ...headers,
      },
      ...(body ? { body: JSON.stringify(body) } : {}),
    });
    return answer.ok ? { data: answer.body } : { error: { status: answer.status, data: answer.body } };
  } catch (failure) {
    return { error: { status: 'FETCH_ERROR', data: { detail: failure.message } } };
  }
}

// The access token lives for 15 minutes. After a 401 it is renewed once, and the request is sent again.
async function baseQuery(args, api) {
  const token = api.getState().auth.accessToken;
  const first = await send(args, token);
  if (first.error?.status !== 401 || !token) return first;
  try {
    const now = api.getState().auth.accessToken;
    const fresh = now && now !== token ? now : await refreshSession();
    if (!fresh) {
      api.dispatch(signedOut());
      return first;
    }
    if (fresh !== now) api.dispatch(signedIn(fresh));
    return send(args, fresh);
  } catch (failure) {
    if (!(failure instanceof NetworkError)) throw failure;
    return { error: { status: 'FETCH_ERROR', data: { detail: failure.message } } };
  }
}

const id = encodeURIComponent;
const withKey = (url) => ({ body, idempotencyKey }) => ({ url, method: 'POST', body, headers: { 'Idempotency-Key': idempotencyKey } });

// The app shows the change at once, and takes it back when the server says no.
const changeNotices = (change) => async (value, { dispatch, queryFulfilled }) => {
  const done = dispatch(api.util.updateQueryData('notifications', undefined, (list) => {
    const before = list.items.filter((item) => !item.read).length;
    list.items = change(list.items, value);
    list.unread = Math.max(0, list.unread - before + list.items.filter((item) => !item.read).length);
  }));
  queryFulfilled.catch(() => done.undo());
};

export const api = createApi({
  reducerPath: 'bankingApi',
  baseQuery,
  refetchOnFocus: true,
  refetchOnReconnect: true,
  tagTypes: ['User', 'Account', 'Transaction', 'Deposit', 'Payout', 'Banks', 'Beneficiary', 'Notification', 'Ticket'],
  endpoints: (build) => ({
    currentUser: build.query({ query: () => '/api/v1/auth/me', providesTags: ['User'] }),
    register: build.mutation({ query: (body) => ({ url: '/api/v1/auth/register', method: 'POST', body }) }),
    verifyEmail: build.mutation({ query: (body) => ({ url: '/api/v1/auth/verify-email', method: 'POST', body }) }),
    resendVerification: build.mutation({ query: (body) => ({ url: '/api/v1/auth/resend-verification', method: 'POST', body }) }),
    forgotPassword: build.mutation({ query: (body) => ({ url: '/api/v1/auth/forgot-password', method: 'POST', body }) }),
    changePassword: build.mutation({ query: (body) => ({ url: '/api/v1/auth/change-password', method: 'POST', body }) }),

    myAccounts: build.query({ query: () => '/api/v1/accounts/me', providesTags: ['Account'] }),
    accountActivity: build.query({ query: () => '/api/v1/accounts/me/activity', providesTags: ['Account', 'Transaction', 'Payout', 'Deposit'] }),
    accountStatement: build.query({
      query: ({ accountNumber, afterLineId, size = 200 }) => ({ url: `/api/v1/accounts/${id(accountNumber)}/statement`, params: { size, ...(afterLineId ? { afterLineId } : {}) } }),
      providesTags: ['Account', 'Transaction'],
    }),
    openAccount: build.mutation({ query: (body) => ({ url: '/api/v1/accounts/create', method: 'POST', body }), invalidatesTags: ['Account'] }),
    verificationStatus: build.query({ query: () => '/api/v1/accounts/verification', providesTags: ['Account'] }),
    freezeMyAccounts: build.mutation({ query: () => ({ url: '/api/v1/accounts/me/freeze', method: 'POST' }), invalidatesTags: ['Account'] }),

    beneficiaries: build.query({ query: () => '/api/v1/transfers/beneficiaries', providesTags: ['Beneficiary'] }),
    addBeneficiary: build.mutation({ query: (body) => ({ url: '/api/v1/transfers/beneficiaries', method: 'POST', body }), invalidatesTags: ['Beneficiary'] }),
    removeBeneficiary: build.mutation({ query: (number) => ({ url: `/api/v1/transfers/beneficiaries/${id(number)}`, method: 'DELETE' }), invalidatesTags: ['Beneficiary'] }),
    banks: build.query({ query: () => '/api/v1/banks', providesTags: ['Banks'] }),
    nameEnquiry: build.mutation({ query: (body) => ({ url: '/api/v1/transfers/name-enquiry', method: 'POST', body }) }),

    transfer: build.mutation({ query: withKey('/api/v1/transactions'), invalidatesTags: ['Account', 'Transaction', 'Payout'] }),
    // What happened to a payment whose answer was lost. If the bank never got it, the bank also closes its key.
    settlePayment: build.mutation({
      query: ({ kind, idempotencyKey }) => ({
        url: `${kind === 'withdrawal' ? '/api/v1/wallet/withdrawals' : '/api/v1/transactions'}/attempts/settle`,
        method: 'POST',
        headers: { 'Idempotency-Key': idempotencyKey },
      }),
    }),
    verifyTransfer: build.mutation({
      query: ({ transactionId, otp }) => ({ url: `/api/v1/transactions/${id(transactionId)}/verify`, method: 'POST', body: { otp } }),
      invalidatesTags: ['Account', 'Transaction'],
    }),
    transaction: build.query({ query: (number) => `/api/v1/transactions/${id(number)}`, providesTags: ['Transaction'] }),
    // Transfers of all the given accounts. A transfer between two of them is in both answers, so it is kept once.
    transactionHistory: build.query({
      async queryFn(accountNumbers, _api, _options, fetchWithBQ) {
        const answers = await Promise.all(accountNumbers.map((number) => fetchWithBQ(`/api/v1/transactions/account/${id(number)}`)));
        const failed = answers.find((answer) => answer.error);
        if (failed) return { error: failed.error };
        return { data: [...new Map(answers.flatMap((answer) => answer.data).map((tx) => [tx.id, tx])).values()] };
      },
      providesTags: ['Transaction'],
    }),

    createDeposit: build.mutation({ query: withKey('/api/v1/wallet/deposits'), invalidatesTags: ['Deposit', 'Account'] }),
    deposit: build.query({ query: (number) => `/api/v1/wallet/deposits/${id(number)}`, providesTags: ['Deposit'] }),
    createWithdrawal: build.mutation({ query: withKey('/api/v1/wallet/withdrawals'), invalidatesTags: ['Account', 'Transaction', 'Payout'] }),
    withdrawal: build.query({ query: (number) => `/api/v1/wallet/withdrawals/${id(number)}`, providesTags: ['Payout'] }),
    payout: build.query({ query: (number) => `/api/v1/wallet/payouts/${id(number)}`, providesTags: ['Payout'] }),
    cancelWithdrawal: build.mutation({
      query: (number) => ({ url: `/api/v1/wallet/withdrawals/${id(number)}/cancel`, method: 'POST' }),
      invalidatesTags: ['Account', 'Payout'],
    }),
    transferLimits: build.query({
      query: (accountNumber) => ({ url: '/api/v1/wallet/limits', params: { accountNumber } }),
      providesTags: ['Account', 'Payout'],
    }),
    requestPinCode: build.mutation({ query: () => ({ url: '/api/v1/wallet/pin/otp', method: 'POST' }) }),
    changePin: build.mutation({ query: (body) => ({ url: '/api/v1/wallet/pin', method: 'PUT', body }) }),

    // { unread, items: [{ id, kind, title, message, createdAt, read }] }, the newest first
    notifications: build.query({ query: () => '/api/v1/notifications?limit=100', providesTags: ['Notification'] }),
    readNotifications: build.mutation({
      query: (upTo) => ({ url: '/api/v1/notifications/read', method: 'POST', params: { upTo } }),
      // The app shows it at once. The next load brings what the server says.
      async onQueryStarted(upTo, { dispatch, queryFulfilled }) {
        const change = dispatch(api.util.updateQueryData('notifications', undefined, (list) => {
          list.items.forEach((item) => { if (item.id <= upTo) item.read = true; });
          list.unread = list.items.filter((item) => !item.read).length;
        }));
        queryFulfilled.catch(() => change.undo());
      },
    }),
    readNotification: build.mutation({
      query: (number) => ({ url: `/api/v1/notifications/${id(number)}/read`, method: 'POST' }),
      onQueryStarted: changeNotices((items, number) => items.map((item) => (item.id === number ? { ...item, read: true } : item))),
    }),
    deleteNotification: build.mutation({
      query: (number) => ({ url: `/api/v1/notifications/${id(number)}`, method: 'DELETE' }),
      onQueryStarted: changeNotices((items, number) => items.filter((item) => item.id !== number)),
      invalidatesTags: ['Notification'],
    }),
    deleteNotifications: build.mutation({
      query: (upTo) => ({ url: '/api/v1/notifications', method: 'DELETE', params: { upTo } }),
      onQueryStarted: changeNotices((items, upTo) => items.filter((item) => item.id > upTo)),
      invalidatesTags: ['Notification'],
    }),

    // A talk with the support team is { ticket, messages }.
    tickets: build.query({ query: () => '/api/v1/support/tickets', providesTags: ['Ticket'] }),
    ticket: build.query({ query: (number) => `/api/v1/support/tickets/${id(number)}`, providesTags: ['Ticket'] }),
    openTicket: build.mutation({ query: (body) => ({ url: '/api/v1/support/tickets', method: 'POST', body }), invalidatesTags: ['Ticket', 'Notification'] }),
    writeTicket: build.mutation({
      query: ({ number, message }) => ({ url: `/api/v1/support/tickets/${id(number)}/messages`, method: 'POST', body: { message } }),
      invalidatesTags: ['Ticket'],
    }),
    closeTicket: build.mutation({ query: (number) => ({ url: `/api/v1/support/tickets/${id(number)}/close`, method: 'POST' }), invalidatesTags: ['Ticket'] }),

    // Only the demo has these: the emails of the shared customer, the public Stripe key, and whom a new visitor can pay.
    demoInbox: build.query({ query: () => '/demo/inbox' }),
    demoSettings: build.query({ query: () => '/demo/settings' }),
    demoPeople: build.query({ query: () => '/demo/people' }),
  }),
});

export const {
  useCurrentUserQuery, useRegisterMutation, useResendVerificationMutation, useForgotPasswordMutation, useChangePasswordMutation,
  useMyAccountsQuery, useAccountActivityQuery, useLazyAccountStatementQuery, useOpenAccountMutation, useVerificationStatusQuery,
  useFreezeMyAccountsMutation, useBanksQuery, useBeneficiariesQuery, useAddBeneficiaryMutation, useRemoveBeneficiaryMutation, useNameEnquiryMutation, useTransferMutation, useSettlePaymentMutation, useVerifyTransferMutation,
  useTransactionQuery, useTransactionHistoryQuery, useCreateDepositMutation, useDepositQuery, useCreateWithdrawalMutation,
  useWithdrawalQuery, usePayoutQuery, useCancelWithdrawalMutation, useTransferLimitsQuery, useRequestPinCodeMutation,
  useChangePinMutation, useDemoInboxQuery, useDemoPeopleQuery, useDemoSettingsQuery, useVerifyEmailMutation,
  useNotificationsQuery, useReadNotificationsMutation, useReadNotificationMutation, useDeleteNotificationMutation, useDeleteNotificationsMutation,
  useTicketsQuery, useTicketQuery, useOpenTicketMutation, useWriteTicketMutation, useCloseTicketMutation,
} = api;

export const errorText = (failure, fallback) => failure?.data?.detail || failure?.data?.message || failure?.message || fallback;
