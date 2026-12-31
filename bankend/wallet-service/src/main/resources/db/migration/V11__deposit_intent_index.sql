-- V11: a chargeback from Stripe names the payment intent, and not our deposit.
CREATE INDEX ix_deposit_payment_intent ON deposit (payment_intent_id);
