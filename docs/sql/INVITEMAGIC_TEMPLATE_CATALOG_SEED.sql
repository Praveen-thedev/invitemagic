-- Run with the approved database already selected and after release resource verification.
-- Only missing codes are inserted. Existing IDs, names, categories and inactive flags are preserved.
INSERT INTO templates (template_code, template_name, category, active)
SELECT seed.template_code, seed.template_name, seed.category, TRUE
FROM (
    SELECT 'ROYAL_GOLD' AS template_code, 'Royal Gold Wedding' AS template_name, 'WEDDING' AS category
    UNION ALL SELECT 'BOTANICAL', 'Modern Botanical Wedding', 'WEDDING'
    UNION ALL SELECT 'ROYAL_MAROON', 'Royal Maroon Wedding', 'WEDDING'
    UNION ALL SELECT 'ROYAL_PALACE_CARD', 'Royal Palace', 'PALACE'
    UNION ALL SELECT 'FLORAL_ROMANCE_CARD', 'Floral Romance', 'BOTANICAL'
    UNION ALL SELECT 'DIVINE_HERITAGE_CARD', 'Divine Heritage', 'HERITAGE'
    UNION ALL SELECT 'BLACK_GOLD_CARD', 'Black & Gold', 'ART_DECO'
    UNION ALL SELECT 'MODERN_ELEGANCE_CARD', 'Modern Elegance', 'EDITORIAL'
) AS seed
WHERE NOT EXISTS (
    SELECT 1 FROM templates AS existing WHERE existing.template_code = seed.template_code
)
ON DUPLICATE KEY UPDATE template_code = templates.template_code;
