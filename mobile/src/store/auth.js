import { createSlice } from '@reduxjs/toolkit';

// status: 'starting' until we know if there is a saved login, then 'in', 'out', or 'offline' when the bank cannot be reached.
// The access token is only in memory.
const slice = createSlice({
  name: 'auth',
  initialState: { status: 'starting', accessToken: null },
  reducers: {
    starting: () => ({ status: 'starting', accessToken: null }),
    signedIn: (_state, { payload }) => ({ status: 'in', accessToken: payload }),
    signedOut: () => ({ status: 'out', accessToken: null }),
    offline: () => ({ status: 'offline', accessToken: null }),
  },
});

export const { starting, signedIn, signedOut, offline } = slice.actions;
export default slice.reducer;
