-- V15 · Receta médica estructurada, por medicamento: la nota de consulta ya tiene `tratamiento` en
-- texto libre para las indicaciones generales, pero cada fármaco necesita su propio registro para
-- poder suspenderse de manera individual sin reescribir toda la receta.

-- Una prescripción siempre cuelga de la nota de consulta que la originó. No repite paciente, médico
-- ni organización: se resuelven atravesando `prescripcion -> nota_consulta -> cita -> ...`, igual que
-- ya hace `NotaConsultaRepository` con sus propias consultas. Que esa nota sea siempre una original
-- (no una corrección) lo exige el servicio, no un CHECK: comprobarlo requiere leer
-- `nota_consulta.correccion_de`, una columna de la misma tabla referenciada, no de esta.
CREATE TABLE IF NOT EXISTS prescripcion (
    id                  UUID                     DEFAULT gen_random_uuid() NOT NULL,
    nota_consulta_id    UUID                     NOT NULL,
    medicamento         TEXT                     NOT NULL,
    nombre_comercial    TEXT,
    dosis               TEXT                     NOT NULL,
    via_administracion  TEXT,
    frecuencia          TEXT                     NOT NULL,
    duracion            TEXT                     NOT NULL,
    instrucciones       TEXT,
    activo              BOOLEAN                  DEFAULT TRUE NOT NULL,
    created_at          TIMESTAMP WITH TIME ZONE DEFAULT NOW() NOT NULL,
    CONSTRAINT prescripcion_pkey PRIMARY KEY (id),
    CONSTRAINT prescripcion_nota_consulta_id_fkey
        FOREIGN KEY (nota_consulta_id) REFERENCES nota_consulta (id)
    );

CREATE INDEX IF NOT EXISTS idx_prescripcion_nota_consulta ON prescripcion (nota_consulta_id);
