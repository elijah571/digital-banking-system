import { baseApi } from './baseApi';
import { onePage } from './onePage';

export const adminApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    users: build.query({
      query: (params) => ({ url: '/api/v1/users', params }),
      providesTags: ['User'],
    }),
    searchUsers: build.query({
      query: (params) => ({ url: '/api/v1/users', params }),
      transformResponse: onePage,
      providesTags: ['User'],
    }),
    user: build.query({
      query: (id) => `/api/v1/users/${encodeURIComponent(id)}`,
      providesTags: ['User'],
    }),
    updateUser: build.mutation({
      query: ({ id, body }) => ({
        url: `/api/v1/users/${encodeURIComponent(id)}`,
        method: 'PATCH',
        body,
      }),
      invalidatesTags: ['User', 'AccessRequest', 'Audit'],
    }),
    createStaff: build.mutation({
      query: (body) => ({ url: '/api/v1/users/staff', method: 'POST', body }),
      invalidatesTags: ['User', 'AccessRequest', 'Audit'],
    }),
    accessRequests: build.query({
      query: (status = 'PENDING') => ({ url: '/api/v1/users/access-requests', params: { status } }),
      providesTags: ['AccessRequest'],
    }),
    // A failed decision also reloads the list: someone else may have decided first.
    approveAccessRequest: build.mutation({
      query: (id) => ({ url: `/api/v1/users/access-requests/${encodeURIComponent(id)}/approve`, method: 'POST' }),
      invalidatesTags: ['AccessRequest', 'User', 'Audit'],
    }),
    rejectAccessRequest: build.mutation({
      query: (id) => ({ url: `/api/v1/users/access-requests/${encodeURIComponent(id)}/reject`, method: 'POST' }),
      invalidatesTags: ['AccessRequest', 'Audit'],
    }),
    pendingPayouts: build.query({
      query: (params) => ({ url: '/api/v1/admin/payouts', params }),
      providesTags: ['Payout', 'Withdrawal'],
    }),
    manualReviewPayouts: build.query({
      query: (params = {}) => ({
        url: '/api/v1/admin/payouts',
        params: { state: 'REQUIRES_MANUAL_REVIEW', ...params },
      }),
      providesTags: ['Payout', 'Withdrawal'],
    }),
    reroutePayout: build.mutation({
      query: ({ id, provider }) => ({
        url: `/api/v1/admin/payouts/${encodeURIComponent(id)}/reroute`,
        method: 'POST',
        params: { provider },
      }),
      invalidatesTags: ['Payout', 'Withdrawal', 'Audit'],
    }),
    cancelAndRefundPayout: build.mutation({
      query: ({ id, reason }) => ({
        url: `/api/v1/admin/payouts/${encodeURIComponent(id)}/cancel-and-refund`,
        method: 'POST',
        body: { reason },
      }),
      invalidatesTags: ['Payout', 'Withdrawal', 'Account', 'Audit'],
    }),
    adminMerchants: build.query({
      query: () => '/api/v1/admin/merchants',
      providesTags: ['Merchant'],
    }),
    adminAudit: build.query({
      query: (params) => ({ url: '/api/v1/admin/audit', params }),
      providesTags: ['Audit'],
    }),
    reconciliation: build.query({
      query: () => '/api/v1/admin/ledger/reconciliation',
      providesTags: ['Reconciliation'],
    }),
    kycReviews: build.query({ query: () => '/api/v1/accounts/verification/admin/reviews', providesTags: ['KycReview'] }),
    // Opened only when the reviewer asks, because each opening is in the audit log. Not kept after the page is closed.
    kycPapers: build.query({
      query: ({ ownerId, type }) => ({ url: `/api/v1/accounts/verification/admin/reviews/${encodeURIComponent(ownerId)}/papers`, params: { type } }),
      keepUnusedDataFor: 0,
    }),
    reviewKyc: build.mutation({
      query: ({ ownerId, type, approve, reason = '' }) => ({
        url: `/api/v1/accounts/verification/admin/reviews/${encodeURIComponent(ownerId)}`,
        method: 'POST', params: { type, approve, reason },
      }), invalidatesTags: ['KycReview', 'Account', 'Audit'],
    }),
    adjustAccount: build.mutation({
      query: ({ accountNumber, action, amount, reason, idempotencyKey = crypto.randomUUID() }) => ({
        url: `/api/v1/admin/accounts/${encodeURIComponent(accountNumber)}/${action}`,
        method: 'PUT',
        params: { amount, reason },
        headers: { 'Idempotency-Key': idempotencyKey },
      }),
      invalidatesTags: ['Adjustment', 'Audit'],
    }),
    adjustments: build.query({
      query: (status = 'PENDING') => ({ url: '/api/v1/admin/adjustments', params: { status, limit: 200 } }),
      providesTags: ['Adjustment'],
    }),
    approveAdjustment: build.mutation({
      query: (id) => ({ url: `/api/v1/admin/adjustments/${encodeURIComponent(id)}/approve`, method: 'POST' }),
      invalidatesTags: ['Adjustment', 'Account', 'Reconciliation', 'Audit'],
    }),
    rejectAdjustment: build.mutation({
      query: ({ id, reason }) => ({
        url: `/api/v1/admin/adjustments/${encodeURIComponent(id)}/reject`,
        method: 'POST',
        params: { reason },
      }),
      invalidatesTags: ['Adjustment', 'Audit'],
    }),
    approvePayout: build.mutation({
      query: ({ id }) => ({
        url: `/api/v1/wallet/withdrawals/${encodeURIComponent(id)}/approve`,
        method: 'POST',
      }),
      invalidatesTags: ['Payout', 'Withdrawal', 'Audit'],
    }),
    rejectPayout: build.mutation({
      query: ({ id, reason = 'Rejected by operations review' }) => ({
        url: `/api/v1/wallet/withdrawals/${encodeURIComponent(id)}/reject`,
        method: 'POST',
        body: { reason },
      }),
      invalidatesTags: ['Payout', 'Withdrawal', 'Audit'],
    }),
  }),
  overrideExisting: false,
});

export const {
  useUsersQuery,
  useSearchUsersQuery,
  useLazyUsersQuery,
  useUserQuery,
  useLazyUserQuery,
  useUpdateUserMutation,
  usePendingPayoutsQuery,
  useLazyPendingPayoutsQuery,
  useManualReviewPayoutsQuery,
  useLazyManualReviewPayoutsQuery,
  useReroutePayoutMutation,
  useCancelAndRefundPayoutMutation,
  useAdminMerchantsQuery,
  useLazyAdminMerchantsQuery,
  useAdminAuditQuery,
  useLazyAdminAuditQuery,
  useReconciliationQuery,
  useLazyReconciliationQuery,
  useAdjustAccountMutation,
  useAdjustmentsQuery,
  useApproveAdjustmentMutation,
  useRejectAdjustmentMutation,
  useCreateStaffMutation,
  useAccessRequestsQuery,
  useApproveAccessRequestMutation,
  useRejectAccessRequestMutation,
  useApprovePayoutMutation,
  useRejectPayoutMutation,
  useKycReviewsQuery,
  useKycPapersQuery,
  useReviewKycMutation,
} = adminApi;
