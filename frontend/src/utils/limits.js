// The lowest amounts the backend accepts, in naira. They only guide the user; the backend decides. Keep them the same as the
// backend's CARD_DEPOSIT_MIN and WITHDRAWAL_MIN (withdrawals and transfers to other banks).
export const CARD_DEPOSIT_MIN = 20000;
export const BANK_PAYOUT_MIN = 1000;
export const INTERNAL_TRANSFER_MIN = 100;
