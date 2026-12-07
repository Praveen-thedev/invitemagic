-- Reviewed reference data. Run after verifying the target schema and deploying compatible assets.
-- The no-op update preserves any existing row, including an administrator's inactive flag.
INSERT INTO templates (template_code, template_name, category, active)
VALUES ('ROYAL_PALACE_CARD', 'Royal Palace', 'PALACE', TRUE),
       ('FLORAL_ROMANCE_CARD', 'Floral Romance', 'BOTANICAL', TRUE),
       ('DIVINE_HERITAGE_CARD', 'Divine Heritage', 'HERITAGE', TRUE),
       ('BLACK_GOLD_CARD', 'Black & Gold', 'ART_DECO', TRUE),
       ('MODERN_ELEGANCE_CARD', 'Modern Elegance', 'EDITORIAL', TRUE)
ON DUPLICATE KEY UPDATE template_code = templates.template_code;
