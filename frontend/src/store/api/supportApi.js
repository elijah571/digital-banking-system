import { baseApi } from './baseApi';

// A talk is { ticket, messages }. The answer to every action is the whole talk, so the open page changes without another call.
const MINE = '/api/v1/support/tickets';
const STAFF = '/api/v1/support/admin/tickets';

export const supportApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    tickets: build.query({ query: () => MINE, providesTags: ['Ticket'] }),
    ticket: build.query({ query: (id) => `${MINE}/${id}`, providesTags: ['Ticket'] }),
    openTicket: build.mutation({ query: (body) => ({ url: MINE, method: 'POST', body }), invalidatesTags: ['Ticket', 'Notification'] }),
    writeTicket: build.mutation({
      query: ({ id, message }) => ({ url: `${MINE}/${id}/messages`, method: 'POST', body: { message } }),
      invalidatesTags: ['Ticket'],
    }),
    closeTicket: build.mutation({ query: (id) => ({ url: `${MINE}/${id}/close`, method: 'POST' }), invalidatesTags: ['Ticket'] }),
    staffTickets: build.query({ query: (status = 'WAITING') => `${STAFF}?status=${status}`, providesTags: ['Ticket'] }),
    staffTicket: build.query({ query: (id) => `${STAFF}/${id}`, providesTags: ['Ticket'] }),
    answerTicket: build.mutation({
      query: ({ id, message }) => ({ url: `${STAFF}/${id}/messages`, method: 'POST', body: { message } }),
      invalidatesTags: ['Ticket'],
    }),
    takeTicket: build.mutation({ query: (id) => ({ url: `${STAFF}/${id}/take`, method: 'POST' }), invalidatesTags: ['Ticket'] }),
    closeStaffTicket: build.mutation({ query: (id) => ({ url: `${STAFF}/${id}/close`, method: 'POST' }), invalidatesTags: ['Ticket'] }),
  }),
});

export const {
  useTicketsQuery,
  useTicketQuery,
  useOpenTicketMutation,
  useWriteTicketMutation,
  useCloseTicketMutation,
  useStaffTicketsQuery,
  useStaffTicketQuery,
  useAnswerTicketMutation,
  useTakeTicketMutation,
  useCloseStaffTicketMutation,
} = supportApi;
