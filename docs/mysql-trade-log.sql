-- Existing MySQL installations only. Stop all writers and back up trade_logs first.
-- Use the configured table name and preserve any custom column attributes from SHOW CREATE TABLE.
-- These JSON summaries describe trades. Durable item custody stays in trade_pending_returns.
ALTER TABLE trade_logs
    MODIFY COLUMN player1_items LONGTEXT,
    MODIFY COLUMN player2_items LONGTEXT;

-- Verify both columns report longtext before restarting.
SHOW COLUMNS FROM trade_logs WHERE Field IN ('player1_items', 'player2_items');
