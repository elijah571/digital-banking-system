import { baseApi } from './baseApi';

export const banksApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    banks: build.query({
      query: () => '/api/v1/banks',
      providesTags: ['Banks'],
    }),
    nameEnquiry: build.mutation({
      query: (body) => ({
        url: '/api/v1/transfers/name-enquiry',
        method: 'POST',
        body,
      }),
    }),
    beneficiaries: build.query({
      query: () => '/api/v1/transfers/beneficiaries',
      providesTags: ['Beneficiary'],
    }),
    addBeneficiary: build.mutation({
      query: (body) => ({ url: '/api/v1/transfers/beneficiaries', method: 'POST', body }),
      invalidatesTags: ['Beneficiary'],
    }),
    removeBeneficiary: build.mutation({
      query: (id) => ({ url: `/api/v1/transfers/beneficiaries/${encodeURIComponent(id)}`, method: 'DELETE' }),
      invalidatesTags: ['Beneficiary'],
    }),
  }),
  overrideExisting: false,
});

export const {
  useBanksQuery,
  useLazyBanksQuery,
  useNameEnquiryMutation,
  useBeneficiariesQuery,
  useAddBeneficiaryMutation,
  useRemoveBeneficiaryMutation,
} = banksApi;
