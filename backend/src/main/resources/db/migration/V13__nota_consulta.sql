-- V13 · Nota de consulta: el registro clínico que el expediente no tenía. Cuelga de la cita y no del
-- paciente ni de la organización, que se derivan de ella. Una sola original por cita y las correcciones
-- como registro nuevo: sin columnas duplicadas, sin baja lógica y sin ON DELETE en sus tres claves.

CREATE TABLE IF NOT EXISTS nota_consulta (
    id             UUID                     DEFAULT gen_random_uuid() NOT NULL,
    cita_id        UUID,
    autor_id       UUID                     NOT NULL,
    contenido      TEXT                     NOT NULL,
    cerrada_en     TIMESTAMP WITH TIME ZONE,
    correccion_de  UUID,
    created_at     TIMESTAMP WITH TIME ZONE DEFAULT NOW() NOT NULL,
    CONSTRAINT nota_consulta_pkey PRIMARY KEY (id),
    CONSTRAINT uq_nota_consulta_cita_original UNIQUE (cita_id),
    CONSTRAINT nota_consulta_cita_id_fkey
        FOREIGN KEY (cita_id) REFERENCES cita (id),
    CONSTRAINT nota_consulta_autor_id_fkey
        FOREIGN KEY (autor_id) REFERENCES usuario (id),
    CONSTRAINT nota_consulta_correccion_de_fkey
        FOREIGN KEY (correccion_de) REFERENCES nota_consulta (id),
    CONSTRAINT nota_consulta_cita_o_correccion_check
        CHECK ((cita_id IS NOT NULL AND correccion_de IS NULL)
            OR (cita_id IS NULL AND correccion_de IS NOT NULL))
    );

-- El listado por cita entra por aquí. Las correcciones llegan por correccion_de, que no lleva índice.
CREATE INDEX IF NOT EXISTS idx_nota_consulta_cita ON nota_consulta (cita_id);
