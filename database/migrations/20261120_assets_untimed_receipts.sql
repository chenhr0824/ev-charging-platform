-- Apply after 20261120_assets_support.sql.
-- Use the database selected by the caller.

-- Earlier builds stored processing time as occurrence time for these untimed
-- commands. Clear those times so only source timestamps advance the watermark.
UPDATE asset_event_receipt
SET event_occurred_at = NULL
WHERE event_occurred_at IS NOT NULL
  AND (
      request_fingerprint = CONCAT(operation, '|', COALESCE(gun_id, pile_id), '|',
                                   COALESCE(CAST(actor_account_id AS CHAR), ''))
      OR (
          source_module = 'MONITORING'
          AND operation = 'PILE_REFRESH'
          AND request_fingerprint = CONCAT('HEARTBEAT|PILE_REFRESH|', pile_id, '||null')
      )
  );
