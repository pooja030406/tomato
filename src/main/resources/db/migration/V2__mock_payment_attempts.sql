ALTER TABLE payments DROP CONSTRAINT payments_order_id_key;

ALTER TABLE payments
  ADD CONSTRAINT chk_payment_attempt_status CHECK (status IN ('PENDING','SUCCEEDED','FAILED'));

CREATE INDEX idx_payments_order_created ON payments(order_id, created_at DESC);
