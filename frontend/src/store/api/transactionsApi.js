import { baseApi } from './baseApi';

export const transactionsApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    transfer: build.mutation({
      query: ({ body, idempotencyKey = crypto.randomUUID() }) => ({
        url: '/api/v1/transactions',
        method: 'POST',
        body,
        headers: { 'Idempotency-Key': idempotencyKey },
      }),
      invalidatesTags: ['Account', 'Transaction'],
    }),
    verifyTransfer: build.mutation({
      query: ({ transactionId, otp }) => ({
        url: `/api/v1/transactions/${encodeURIComponent(transactionId)}/verify`,
        params: { otp },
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
    transactionHistory: build.query({
      query: (accountNumber) => `/api/v1/transactions/account/${encodeURIComponent(accountNumber)}`,
      providesTags: ['Transaction'],
    }),
  }),
  overrideExisting: false,
});

export const {
  useTransferMutation,
  useVerifyTransferMutation,
  useTransactionQuery,
  useLazyTransactionQuery,
  useAllTransactionsQuery,
  useLazyAllTransactionsQuery,
  useTransactionHistoryQuery,
  useRiskAlertsQuery,
  useReviewRiskAlertMutation,
  useLazyTransactionHistoryQuery,
} = transactionsApi;
