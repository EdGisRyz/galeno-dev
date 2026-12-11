-- V12 · Sexto estado, categoría de recepción al cancelar, motivo propio de la cancelación y vínculo de
-- reprogramación. Aditiva en datos: solo acepta valores nuevos y agrega columnas nulables, sin reescribir
-- filas. Los CHECK se reemplazan con DROP + ADD porque PostgreSQL y H2 no los amplían en sitio.

-- 1. Sexto estado: una cita ya no termina su ciclo en «no asistió».
ALTER TABLE cita DROP CONSTRAINT cita_estado_check;
ALTER TABLE cita ADD CONSTRAINT cita_estado_check
    CHECK (estado IN ('SIN_CONFIRMAR','CONFIRMADA','CANCELADA','REAGENDADA','NO_ASISTIO','ATENDIDA'));

-- 2. Cuarta categoría: sin ella, una cancelación de mostrador se guardaba como ADMIN y la fila mentía.
ALTER TABLE cita DROP CONSTRAINT cita_cancelada_por_check;
ALTER TABLE cita ADD CONSTRAINT cita_cancelada_por_check
    CHECK (cancelada_por IN ('PACIENTE','ADMIN','MEDICO','RECEPCIONISTA'));

-- 3. Columna propia: `motivo` es el motivo clínico de la consulta, no la razón de la baja.
ALTER TABLE cita ADD COLUMN motivo_cancelacion TEXT;

-- 4. Qué cita reemplazó esta. No es única: la cadena de reemplazos es un árbol y una cita no asistida
-- puede volver a reprogramarse.
ALTER TABLE cita ADD COLUMN cita_origen_id UUID;
ALTER TABLE cita ADD CONSTRAINT cita_cita_origen_id_fkey
    FOREIGN KEY (cita_origen_id) REFERENCES cita (id);
