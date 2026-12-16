-- V16 · La inmutabilidad de una nota cerrada pasa del servicio a la base. Hasta aquí solo
-- `NotaConsultaService` impedía reescribir un registro cerrado; un UPDATE directo por SQL se la
-- saltaba sin que nada en el esquema lo supiera. Este trigger es la última palabra: rechaza
-- cualquier UPDATE que cambie una fila cuyo cerrada_en ya tenía valor, sin importar quién lo pida.
--
-- No bloquea un UPDATE que no cambia nada (NEW IS DISTINCT FROM OLD), porque el cierre de la
-- aplicación es idempotente: un reintento de cerrar() sobre una nota ya cerrada no debe fallar.

CREATE FUNCTION nota_consulta_bloquear_actualizacion_cerrada() RETURNS TRIGGER AS $$
BEGIN
    IF OLD.cerrada_en IS NOT NULL AND NEW IS DISTINCT FROM OLD THEN
        RAISE EXCEPTION 'nota_consulta % está cerrada y es inmutable', OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_nota_consulta_inmutabilidad
    BEFORE UPDATE ON nota_consulta
    FOR EACH ROW
    EXECUTE FUNCTION nota_consulta_bloquear_actualizacion_cerrada();
