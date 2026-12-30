ALTER TABLE payment_outbox
    ADD COLUMN claim_version INTEGER NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_payment_outbox_claim_version CHECK (claim_version >= 0);
