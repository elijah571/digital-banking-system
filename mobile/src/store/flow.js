import { createSlice } from '@reduxjs/toolkit';
import { signedOut } from './auth';

// What the customer is filling in, shared by the steps of one payment. The PIN is never kept here.
const emptyTransfer = {
  type: 'Bank transfer', bank: '', bankCode: '', accountNumber: '', accountId: '', amount: '', note: '', recipientName: '', nameEnquiryRef: '',
};
const emptyWithdrawal = { accountId: '', bank: '', bankCode: '', accountNumber: '', amount: '', recipientName: '', nameEnquiryRef: '' };
const initialState = { transfer: emptyTransfer, withdrawal: emptyWithdrawal, result: null };

const slice = createSlice({
  name: 'flow',
  initialState,
  reducers: {
    editTransfer: (state, { payload }) => { Object.assign(state.transfer, payload); },
    editWithdrawal: (state, { payload }) => { Object.assign(state.withdrawal, payload); },
    // The money is on its way: keep what the status page shows, and empty the form.
    submitted: (state, { payload }) => {
      state.result = payload;
      if (payload.kind === 'withdrawal') state.withdrawal = emptyWithdrawal;
      else state.transfer = emptyTransfer;
    },
  },
  // The next person on this phone sees nothing of the last one.
  extraReducers: (build) => { build.addCase(signedOut, () => initialState); },
});

export const { editTransfer, editWithdrawal, submitted } = slice.actions;
export default slice.reducer;
