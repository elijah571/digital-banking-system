import { baseApi } from './baseApi';

export const notificationsApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    // { unread, items: [{ id, kind, title, message, createdAt, read }] }, the newest first
    notifications: build.query({
      query: () => '/api/v1/notifications',
      providesTags: ['Notification'],
    }),
    readNotifications: build.mutation({
      query: (upTo) => ({ url: `/api/v1/notifications/read?upTo=${encodeURIComponent(upTo)}`, method: 'POST' }),
      // The page shows it at once. The next load brings what the server says.
      async onQueryStarted(upTo, { dispatch, queryFulfilled }) {
        const change = dispatch(
          baseApi.util.updateQueryData('notifications', undefined, (list) => {
            list.items.forEach((item) => {
              if (item.id <= upTo) item.read = true;
            });
            list.unread = list.items.filter((item) => !item.read).length;
          })
        );
        queryFulfilled.catch(() => change.undo());
      },
    }),
  }),
});

export const { useNotificationsQuery, useReadNotificationsMutation } = notificationsApi;
