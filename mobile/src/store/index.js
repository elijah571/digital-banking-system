import { configureStore } from '@reduxjs/toolkit';
import { setupListeners } from '@reduxjs/toolkit/query';
import { AppState } from 'react-native';
import { api } from './api';
import auth, { signedOut } from './auth';
import flow from './flow';

export const store = configureStore({
  reducer: { [api.reducerPath]: api.reducer, auth, flow },
  middleware: (getDefault) =>
    getDefault().concat(api.middleware, (store) => (next) => (action) => {
      const result = next(action);
      // After a sign-out nothing of the old customer stays in memory.
      if (signedOut.match(action)) store.dispatch(api.util.resetApiState());
      return result;
    }),
});

// The numbers are loaded again when the customer comes back to the app.
setupListeners(store.dispatch, (dispatch, { onFocus, onFocusLost }) => {
  const watch = AppState.addEventListener('change', (state) => dispatch(state === 'active' ? onFocus() : onFocusLost()));
  return () => watch.remove();
});
