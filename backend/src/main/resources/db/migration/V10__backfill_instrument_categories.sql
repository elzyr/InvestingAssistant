UPDATE instrument
SET asset_category = CASE
    WHEN type = 'BOND' THEN 'TREASURY_BONDS'
    WHEN type = 'ETF' AND LOWER(name) LIKE '%emerging%' THEN 'EMERGING_MARKETS'
    WHEN type = 'ETF' AND (LOWER(name) LIKE '%all-world%' OR LOWER(name) LIKE '%all world%' OR LOWER(name) LIKE '%acwi%') THEN 'ETF_ALL_WORLD'
    WHEN type = 'ETF' AND LOWER(name) LIKE '%msci world%' THEN 'ETF_WORLD'
    WHEN type = 'ETF' AND LOWER(name) LIKE '%s&p 500%' THEN 'SP500'
    WHEN type = 'STOCK' AND currency = 'PLN' AND UPPER(symbol) LIKE '%.WA' THEN 'PL_STOCKS'
    WHEN type = 'STOCK' AND currency = 'USD' AND POSITION('.' IN symbol) = 0 THEN 'US_STOCKS'
    ELSE asset_category
END
WHERE asset_category IS NULL;
