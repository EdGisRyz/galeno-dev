// ─────────────────────────────────────────
// TIPOS EN CUARENTENA — NO EXISTEN EN EL ESQUEMA V1
// ─────────────────────────────────────────
// Estos tipos NO tienen tabla ni contrato en `V1__base_schema.sql`. La ficha de identificación
// salió de esta cuarentena cuando el esquema la adoptó: sus seis campos viven planos en
// `Paciente` (`src/features/pacientes/pacientes.types.ts`), porque `PacienteResponse` los
// devuelve. La nota SOAP, la historia clínica, el interrogatorio, la exploración física y la
// prescripción también salieron: el contrato real llegó con `NotaConsulta`
// (`src/features/expediente/expediente.types.ts`), `HistoriaClinica`
// (`historiaClinica.types.ts`) y `Prescripcion` (`prescripcion.types.ts`).
//
// Nadie debe importar lo que queda aquí como si fuera un contrato real: hoy solo lo consume
// `MarcaClinicaPage`, sin historia de usuario ni contrato de backend todavía. No se borra: es la
// referencia de la forma que esa pantalla ya espera.

// Personalización de marca por clínica (branding). No hay tabla en V1: es alcance nuevo del
// anteproyecto actualizado (2026-11-07), sin historia de usuario ni contrato de backend todavía.
export interface MarcaClinica {
  organizacion_id: string;
  color_primario: string; // hex, ej. "#0A4D68"
  fuente_titulos: string; // familia tipográfica de encabezados, ej. "Plus Jakarta Sans"
}
