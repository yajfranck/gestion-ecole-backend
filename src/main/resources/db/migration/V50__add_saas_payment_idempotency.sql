-- Clé fournie par l'opérateur, unique pour toute la plateforme. Les paiements antérieurs restent sans clé.
ALTER TABLE saas_payments ADD COLUMN idempotency_key VARCHAR(100);
ALTER TABLE saas_payments ADD CONSTRAINT uq_saas_payments_idempotency_key UNIQUE (idempotency_key);
