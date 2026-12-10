-- V11 · Las API keys de un tenant se guardan cifradas: el esquema lo declara
--
-- Las cuatro columnas de `configuracion_tenant` (notif_api_key, storage_api_key,
-- payment_api_key, audit_api_key) siguen siendo TEXT. No cambia el tipo: el texto cifrado tiene la
-- forma
--
--     v1:<base64 de iv (12 bytes) || texto cifrado || tag (16 bytes)>
--
-- es decir, unos 31 caracteres más un 33 % de crecimiento en base64 sobre el texto original, y una
-- API key mide decenas de caracteres. Que la columna admita el valor es todo lo que hacía falta.
--
-- Tampoco hay datos que migrar, y conviene que quede escrito para que nadie lo "arregle" después:
-- ningún código escribía estas columnas antes de esta versión (los getters de ConfiguracionTenant
-- existían para el sprint que las consuma, sin setters ni endpoint), así que una base existente no
-- tiene ningún valor en claro que re-cifrar. Re-cifrar con AES-GCM exige pasar por la llave maestra,
-- que no vive en la base: un UPDATE con SQL no podría hacerlo ni siquiera si hubiera filas.
--
-- Lo que sí aporta esta migración es dejar el contrato en el esquema, donde lo mira quien depura con
-- un cliente SQL: lo que hay en esa columna no es una key, es un dato cifrado con una versión. Sin
-- este comentario, el primer operador que vea `v1:` va a suponer que la columna está corrupta.
--
-- Los saltos de línea del formato son una descripción, no parte del valor: el dato cifrado es una
-- sola línea sin espacios.
--
-- Sobre la rotación: la versión viaja en el dato, no en el esquema. Rotar la llave maestra no
-- reescribe la tabla a ciegas —cada fila dice con qué versión se cifró— y no necesita otra
-- migración; el procedimiento completo está en docs/decisiones.md (ADR-017).
COMMENT ON COLUMN configuracion_tenant.notif_api_key
    IS 'API key de notificaciones cifrada con AES-GCM, en el formato v1:<base64 de iv||texto cifrado||tag>; nunca en claro';

COMMENT ON COLUMN configuracion_tenant.storage_api_key
    IS 'API key de almacenamiento cifrada con AES-GCM, en el formato v1:<base64 de iv||texto cifrado||tag>; nunca en claro';

COMMENT ON COLUMN configuracion_tenant.payment_api_key
    IS 'API key de pagos cifrada con AES-GCM, en el formato v1:<base64 de iv||texto cifrado||tag>; nunca en claro';

COMMENT ON COLUMN configuracion_tenant.audit_api_key
    IS 'API key de auditoría cifrada con AES-GCM, en el formato v1:<base64 de iv||texto cifrado||tag>; nunca en claro';
