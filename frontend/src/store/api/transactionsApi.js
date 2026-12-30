import { baseApi } from './baseApi';
import { onePage } from './onePage';

export const transactionsApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    transfer: build.mutation({
      query: ({ body, idempotencyKey }) => ({
        url: '/api/v1/transactions',
        method: 'POST',
        body,
        headers: { 'Idempotency-Key': idempotencyKey },
      }),
      invalidatesTags: ['Account', 'Transaction'],
    }),
    // What happened to a payment whose answer was lost. If the bank never got it, the bank also closes its key.
    settlePayment: build.mutation({
      query: ({ kind, idempotencyKey }) => ({
        url: `${kind === 'withdrawal' ? '/api/v1/wallet/withdrawals' : '/api/v1/transactions'}/attempts/settle`,
        method: 'POST',
        headers: { 'Idempotency-Key': idempotencyKey },
      }),
    }),
    verifyTransfer: build.mutation({
      query: ({ transactionId, otp }) => ({
        url: `/api/v1/transactions/${encodeURIComponent(transactionId)}/verify`,
        body: { otp },
        method: 'POST',
      }),
      invalidatesTags: ['Account', 'Transaction'],
    }),
    transaction: build.query({
      query: (id) => `/api/v1/transactions/${encodeURIComponent(id)}`,
      providesTags: ['Transaction'],
    }),
    allTransactions: build.query({
      // Issue 15: admin list is keyset-paginated and capped server-side (hard max 200).
      // Request the max page so the ops dashboard counts stay meaningful. Body is still a plain array.
      query: ({ limit = 200, cursor } = {}) => ({
        url: '/api/v1/transactions',
        params: { limit, ...(cursor ? { cursor } : {}) },
      }),
      providesTags: ['Transaction'],
    }),
    searchTransactions: build.query({
      query: (params) => ({ url: '/api/v1/transactions', params }),
      transformResponse: onePage,
      providesTags: ['Transaction'],
    }),
    riskAlerts: build.query({
      query: (reviewed = false) => ({ url: '/api/v1/transactions/risk-alerts', params: { reviewed, limit: 200 } }),
      providesTags: ['RiskAlert'],
    }),
    reviewRiskAlert: build.mutation({
      query: ({ id, outcome, note }) => ({
        url: `/api/v1/transactions/${encodeURIComponent(id)}/risk-review`,
        method: 'POST',
        params: { outcome, note },
      }),
      invalidatesTags: ['RiskAlert', 'Audit'],
    }),
    // Transfers of all the given accounts. A transfer between two of them is in both answers, so it is kept once.
    transactionHistory: build.query({
      async queryFn(accountNumbers, _api, _options, fetchWithBQ) {
        const answers = await Promise.all(
          accountNumbers.map((number) => fetchWithBQ(`/api/v1/transactions/account/${encodeURIComponent(number)}`))
        );
        const failed = answers.find((answer) => answer.error);
        if (failed) return { error: failed.error };
        return { data: [...new Map(answers.flatMap((answer) => answer.data).map((tx) => [tx.id, tx])).values()] };
      },
      providesTags: ['Transaction'],
    }),
  }),
  overrideExisting: false,
});

export const {
  useTransferMutation,
  useSettlePaymentMutation,
  useVerifyTransferMutation,
  useTransactionQuery,
  useLazyTransactionQuery,
  useAllTransactionsQuery,
  useSearchTransactionsQuery,
  useLazyAllTransactionsQuery,
  useTransactionHistoryQuery,
  useRiskAlertsQuery,
  useReviewRiskAlertMutation,
  useLazyTransactionHistoryQuery,
} = transactionsApi;
