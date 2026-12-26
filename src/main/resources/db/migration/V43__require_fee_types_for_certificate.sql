-- Types de frais à solder avant la délivrance du certificat de scolarité ; chaque école ajuste ce choix.
ALTER TABLE tuition_fee_types ADD COLUMN certificate_required BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE tuition_fee_types SET certificate_required = TRUE WHERE system = TRUE AND code = 'INSCRIPTION';
