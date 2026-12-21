ALTER TABLE payment_outbox
    ADD COLUMN claimed_until TIMESTAMPTZ;
