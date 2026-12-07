-- Cycles scolaires couverts par un établissement, dans les deux sous-systèmes officiels du
-- Cameroun. Un établissement peut en cumuler plusieurs : PRIMAIRE et COLLEGE pour un groupe
-- scolaire, COLLEGE et SECONDARY pour un établissement bilingue. Le sous-système se déduit du
-- cycle et n'est donc pas stocké séparément.
CREATE TABLE establishment_types (
    establishment_id UUID NOT NULL,
    type VARCHAR(32) NOT NULL,
    CONSTRAINT pk_establishment_types PRIMARY KEY (establishment_id, type),
    CONSTRAINT fk_establishment_types_establishment FOREIGN KEY (establishment_id)
        REFERENCES establishments (id),
    CONSTRAINT ck_establishment_types_type CHECK (type IN (
        'MATERNELLE', 'PRIMAIRE', 'COLLEGE', 'LYCEE',
        'NURSERY', 'PRIMARY', 'SECONDARY', 'HIGH_SCHOOL'))
);

-- Aucun type n'est attribué aux établissements existants : le cycle est une décision métier que la
-- migration n'invente pas. Ces établissements restent lisibles et doivent être typés via
-- PATCH /api/v1/establishments/{establishmentId}.
