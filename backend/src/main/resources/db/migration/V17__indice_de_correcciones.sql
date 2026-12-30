-- V17 · El índice de las correcciones: `correccion_de` es clave foránea de la propia tabla y el camino
-- obligado de toda corrección y de su lectura, así que sin índice ese salto se paga en cada lectura. Solo se
-- añade el índice: ni columnas, ni restricciones, ni cambios de la V13. La V16, el disparador de
-- inmutabilidad, vive en `db/migration-postgres` y no toca esta migración portátil.

CREATE INDEX IF NOT EXISTS idx_nota_consulta_correccion_de ON nota_consulta (correccion_de);
