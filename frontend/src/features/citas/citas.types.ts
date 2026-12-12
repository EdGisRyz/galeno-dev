// Tipos TypeScript del dominio Cita.
//
// Espejo del contrato real del backend (`CitaController`): `CitaResponse` y los cuatro DTO de
// entrada, en camelCase, igual que `Paciente` y `Medico` —Jackson serializa los records del
// backend en camelCase por defecto—.
//
// La cita viaja PLANA: las asociaciones son identificadores (`pacienteId`, `medicoId`,
// `consultorioId`) y el nombre de cada una lo resuelve la pantalla contra las colecciones que ya
// tiene cargadas. Un `Cita` con `paciente`, `medico`, `consultorio` o `pago` embebidos es la forma
// del mock viejo, no la del backend.
//
// Las fechas son `string` en el cliente: el transporte es JSON y el backend las serializa como
// ISO-8601 con desplazamiento explícito. `duracionMin` es un `short` en el backend y un `number`
// aquí.

/** Estados de una cita, en el orden del `CHECK` de la tabla y del enum `EstadoCita` del backend.
 *  `ATENDIDA` entró en la migración V12; el cliente la admite porque el backend la admite. */
export type EstadoCita =
  | 'SIN_CONFIRMAR'
  | 'CONFIRMADA'
  | 'CANCELADA'
  | 'REAGENDADA'
  | 'NO_ASISTIO'
  | 'ATENDIDA';

/** Categoría del rol que canceló, según el `CHECK` de `cita_cancelada_por`. El cliente NO la elige
 *  al cancelar: el backend la deriva del rol del token; se lee para mostrar el historial. */
export type CanceladaPor = 'PACIENTE' | 'ADMIN' | 'MEDICO' | 'RECEPCIONISTA';

/** `CitaResponse`, con sus catorce campos en el orden del contrato. */
export interface Cita {
  id: string;
  organizacionId: string;
  pacienteId: string;
  medicoId: string;
  consultorioId: string;
  /** Inicio de la cita, ISO-8601 con el desplazamiento con que se agendó. */
  fechaHora: string;
  /** Duración en minutos, heredada del bloque de horario del médico (`short` en el backend). */
  duracionMin: number;
  estado: EstadoCita;
  /** Motivo clínico de la consulta; `null` si no se registró. */
  motivo?: string | null;
  /** Razón de la cancelación; `null` mientras la cita no esté cancelada. */
  motivoCancelacion?: string | null;
  /** Instante de la cancelación, ISO-8601; `null` mientras no esté cancelada. */
  canceladaEn?: string | null;
  canceladaPor?: CanceladaPor | null;
  /** Cita que esta reemplazó al reprogramarse; `null` si es la primera agendación. */
  citaOrigenId?: string | null;
  createdAt: string;
}

/** Cuerpo de `POST /organizaciones/{organizacionId}/citas`. Ni la duración (la dicta el bloque de
 *  horario que contiene la fecha) ni el estado (nace en la columna) se envían. */
export interface AltaDeCitaRequest {
  pacienteId: string;
  medicoId: string;
  consultorioId: string;
  /** ISO-8601 con desplazamiento explícito; debe caer dentro de un bloque de horario del médico. */
  fechaHora: string;
  motivo?: string | null;
}

/** Cuerpo de `PATCH /citas/{id}/estado`. `CANCELADA` no se admite por esta vía: responde 400 y la
 *  cancelación tiene su propia operación, que exige motivo. */
export interface CambioDeEstadoDeCitaRequest {
  estado: EstadoCita;
}

/** Cuerpo de `POST /citas/{id}/cancelar`: el motivo es obligatorio; la fecha y la categoría de
 *  quien cancela las pone el servidor. */
export interface CancelacionDeCitaRequest {
  motivo: string;
}

/** Cuerpo de `POST /citas/{id}/reprogramar`: paciente, médico y motivo se copian de la original. */
export interface ReprogramacionDeCitaRequest {
  /** ISO-8601 con desplazamiento explícito; debe ser futuro y caer en un bloque del médico. */
  fechaHora: string;
  consultorioId: string;
}
