-- Migración aditiva y compatible para soportar claves de idempotencia en pedidos.
-- Conserva todos los pedidos históricos con clave_idempotencia = NULL.
ALTER TABLE pedidos ADD COLUMN IF NOT EXISTS clave_idempotencia VARCHAR(64);
CREATE UNIQUE INDEX IF NOT EXISTS uq_pedidos_usuario_idempotencia
    ON pedidos (usuario_id, clave_idempotencia)
    WHERE clave_idempotencia IS NOT NULL;
