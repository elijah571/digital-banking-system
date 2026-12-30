import { baseApi } from './baseApi';

// The page shows the change at once, and takes it back when the server says no.
const changeList = (change) => async (value, { dispatch, queryFulfilled }) => {
  const done = dispatch(
    baseApi.util.updateQueryData('notifications', undefined, (list) => {
      const before = list.items.filter((item) => !item.read).length;
      list.items = change(list.items, value);
      list.unread = Math.max(0, list.unread - before + list.items.filter((item) => !item.read).length);
    })
  );
  queryFulfilled.catch(() => done.undo());
};

export const notificationsApi = baseApi.injectEndpoints({
  endpoints: (build) => ({
    // { unread, items: [{ id, kind, title, message, createdAt, read }] }, the newest first
    notifications: build.query({
      query: () => '/api/v1/notifications?limit=100',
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
    readNotification: build.mutation({
      query: (id) => ({ url: `/api/v1/notifications/${id}/read`, method: 'POST' }),
      onQueryStarted: changeList((items, id) => items.map((item) => (item.id === id ? { ...item, read: true } : item))),
    }),
    deleteNotification: build.mutation({
      query: (id) => ({ url: `/api/v1/notifications/${id}`, method: 'DELETE' }),
      onQueryStarted: changeList((items, id) => items.filter((item) => item.id !== id)),
      invalidatesTags: ['Notification'],
    }),
    deleteNotifications: build.mutation({
      query: (upTo) => ({ url: `/api/v1/notifications?upTo=${encodeURIComponent(upTo)}`, method: 'DELETE' }),
      onQueryStarted: changeList((items, upTo) => items.filter((item) => item.id > upTo)),
      invalidatesTags: ['Notification'],
    }),
  }),
});

export const {
  useNotificationsQuery,
  useReadNotificationsMutation,
  useReadNotificationMutation,
  useDeleteNotificationMutation,
  useDeleteNotificationsMutation,
} = notificationsApi;
