import type { Usuario } from '@/features/usuarios/usuarios.types';
import type { Cita } from '@/features/citas/citas.types';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import type { Diagnostico, NotaConsulta } from '@/features/expediente/expediente.types';
import type { HorarioMedico, Medico } from '@/features/medicos/medicos.types';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import type { Pago } from '@/features/pagos/pagos.types';
import type { Prescription } from '@/types/futuro.types';

export const mockOrganization: Organizacion = {
  id: 'org-001',
  nombre: 'Clínica Médica San Rafael',
  plan: 'CLINICA',
  activo: true,
  createdAt: new Date('2026-01-01').toISOString(),
};

export const mockUsers: Usuario[] = [
  {
    id: 'usr-admin-1',
    organizacionId: 'org-001',
    email: 'admin@sanrafael.com',
    rol: 'ADMIN',
    activo: true,
    createdAt: new Date('2026-01-01').toISOString(),
  },
  {
    id: 'usr-doc-1',
    organizacionId: 'org-001',
    medicoId: 'med-001',
    email: 'dra.elena@sanrafael.com',
    rol: 'MEDICO',
    activo: true,
    createdAt: new Date('2026-01-02').toISOString(),
  },
  {
    id: 'usr-doc-2',
    organizacionId: 'org-001',
    medicoId: 'med-002',
    email: 'dr.roberto@sanrafael.com',
    rol: 'MEDICO',
    activo: true,
    createdAt: new Date('2026-01-03').toISOString(),
  },
];

export const mockClinicRooms: Consultorio[] = [
  {
    id: 'room-101',
    organizacionId: 'org-001',
    nombre: 'Consultorio 101 - Medicina General',
    direccion: 'Planta Baja, Pasillo Central',
    telefono: '951-501-2001',
    activo: true,
    createdAt: new Date('2026-01-01').toISOString(),
  },
  {
    id: 'room-102',
    organizacionId: 'org-001',
    nombre: 'Consultorio 102 - Pediatría y Nutrición',
    direccion: 'Planta Alta, Módulo B',
    telefono: '951-501-2002',
    activo: true,
    createdAt: new Date('2026-01-01').toISOString(),
  },
];

// `duracionConsultaMin` no existe en `MedicoResponse`: la duración real vive por bloque en
// `HorarioMedico.duracionConsulta`. Se conserva aquí solo como atajo del mock: el alta de cita del
// contrato no envía la duración, así que el adaptador la hereda del bloque que contiene la hora (o
// de este valor si la fecha cae fuera de todo bloque).
export const mockDoctors: (Medico & { duracionConsultaMin?: number })[] = [
  {
    id: 'med-001',
    organizacionId: 'org-001',
    consultorioId: 'room-101',
    nombre: 'Dra. Elena Ruiz Morales',
    especialidad: 'Medicina General',
    cedula: 'CED-10928374',
    telefono: '951-111-2233',
    tarifaBase: 500,
    duracionConsultaMin: 30,
    activo: true,
  },
  {
    id: 'med-002',
    organizacionId: 'org-001',
    consultorioId: 'room-102',
    nombre: 'Dr. Roberto Vargas Silva',
    especialidad: 'Pediatría y Control Infantil',
    cedula: 'CED-55667788',
    telefono: '951-444-5566',
    tarifaBase: 700,
    duracionConsultaMin: 45,
    activo: true,
  },
];

export const mockDoctorSchedules: HorarioMedico[] = [
  // Dra. Elena atiende de lunes a viernes 09:00 a 14:00, y el jueves en el consultorio 102: el
  // caso que motivó el consultorio por bloque (cuatro días en un aula, uno en otra).
  ...[1, 2, 3, 5].map((dia) => ({
    id: `sch-elena-${dia}`,
    medicoId: 'med-001',
    consultorioId: 'room-101',
    consultorioNombre: 'Consultorio 101 - Medicina General',
    diaSemana: dia,
    horaInicio: '09:00:00',
    horaFin: '14:00:00',
    duracionConsulta: 30 as const,
  })),
  {
    id: 'sch-elena-4',
    medicoId: 'med-001',
    consultorioId: 'room-102',
    consultorioNombre: 'Consultorio 102 - Pediatría y Nutrición',
    diaSemana: 4,
    horaInicio: '09:00:00',
    horaFin: '14:00:00',
    duracionConsulta: 30 as const,
  },
  // Dr. Roberto (Lunes, Miércoles, Viernes 10:00 a 16:00)
  ...[1, 3, 5].map((dia) => ({
    id: `sch-roberto-${dia}`,
    medicoId: 'med-002',
    consultorioId: 'room-102',
    consultorioNombre: 'Consultorio 102 - Pediatría y Nutrición',
    diaSemana: dia,
    horaInicio: '10:00:00',
    horaFin: '16:00:00',
    duracionConsulta: 45 as const,
  })),
];

/**
 * Vínculos médico-consultorio del mock: refleja la tabla `medico_consultorio` del backend.
 *
 * El consultorio principal de cada médico figura asignado —el backend lo asigna al crear el
 * médico— y la Dra. Elena tiene además el 102, que es donde atiende el jueves.
 */
export const mockMedicoConsultorios: { medicoId: string; consultorioId: string }[] = [
  { medicoId: 'med-001', consultorioId: 'room-101' },
  { medicoId: 'med-001', consultorioId: 'room-102' },
  { medicoId: 'med-002', consultorioId: 'room-102' },
];

/**
 * Directorio simulado de pacientes.
 *
 * La ficha va en **campos planos** (S6), la misma forma que devuelve `PacienteResponse`: el
 * parentesco es su propio campo y no va embebido en el nombre del responsable, que es como estaba
 * cuando el backend todavía no lo declaraba.
 */
export const mockPatients: Paciente[] = [
  {
    id: 'pac-001',
    organizacionId: 'org-001',
    nombre: 'María del Carmen Sánchez Gómez',
    telefono: '951-234-5678',
    fechaNacimiento: '1988-05-14',
    sexo: 'F',
    email: 'carmen.sanchez@email.com',
    notas: 'Alergia conocida a la Penicilina.',
    activo: true,
    createdAt: new Date('2026-02-10').toISOString(),
    curp: 'SAGC880514MOCMRL09',
    ocupacion: 'Docente de Secundaria',
    domicilio: 'Calle Benito Juárez 402, Centro, Oaxaca, Oax.',
    nombreResponsable: 'Carlos Sánchez',
    telefonoResponsable: '951-987-6543',
    parentesco: 'Hermano',
  },
  {
    id: 'pac-002',
    organizacionId: 'org-001',
    nombre: 'Juan Carlos Pérez Hernández',
    telefono: '951-345-6789',
    fechaNacimiento: '1975-11-22',
    sexo: 'M',
    email: 'jcperez@email.com',
    notas: 'Hipertensión arterial controlada.',
    activo: true,
    createdAt: new Date('2026-02-15').toISOString(),
    curp: 'PEHJ751122HOCRN03',
    ocupacion: 'Contador Público',
    domicilio: 'Av. Las Palmas 120, Col. Reforma, Oaxaca, Oax.',
    nombreResponsable: 'Ana Laura Gómez',
    telefonoResponsable: '951-654-3210',
    parentesco: 'Esposa',
  },
  {
    id: 'pac-003',
    organizacionId: 'org-001',
    nombre: 'Mateo López Díaz',
    telefono: '951-456-7890',
    fechaNacimiento: '2020-03-08',
    sexo: 'M',
    email: 'mama.mateo@email.com',
    notas: 'Paciente pediátrico en esquema de vacunación.',
    activo: true,
    createdAt: new Date('2026-03-01').toISOString(),
    curp: 'LODM200308HOCPN01',
    ocupacion: 'Estudiante preescolar',
    domicilio: 'Privada Los Pinos 14, Santa Rosa Panzacola, Oaxaca.',
    nombreResponsable: 'Lorena Díaz Ruiz',
    telefonoResponsable: '951-456-7890',
    parentesco: 'Madre',
  },
];

export const mockAppointments: Cita[] = [
  {
    id: 'apt-001',
    organizacionId: 'org-001',
    pacienteId: 'pac-001',
    medicoId: 'med-001',
    consultorioId: 'room-101',
    fechaHora: new Date(new Date().setHours(10, 0, 0, 0)).toISOString(),
    duracionMin: 30,
    estado: 'CONFIRMADA',
    motivo: 'Seguimiento de control de presión y cefalea intermitente',
    motivoCancelacion: null,
    canceladaEn: null,
    canceladaPor: null,
    citaOrigenId: null,
    createdAt: new Date('2026-03-10').toISOString(),
  },
  {
    id: 'apt-002',
    organizacionId: 'org-001',
    pacienteId: 'pac-002',
    medicoId: 'med-001',
    consultorioId: 'room-101',
    fechaHora: new Date(new Date().setHours(11, 0, 0, 0)).toISOString(),
    duracionMin: 30,
    estado: 'SIN_CONFIRMAR',
    motivo: 'Revisión general y fatiga persistente',
    motivoCancelacion: null,
    canceladaEn: null,
    canceladaPor: null,
    citaOrigenId: null,
    createdAt: new Date('2026-03-11').toISOString(),
  },
  {
    id: 'apt-003',
    organizacionId: 'org-001',
    pacienteId: 'pac-003',
    medicoId: 'med-002',
    consultorioId: 'room-102',
    fechaHora: new Date(new Date().setHours(12, 0, 0, 0)).toISOString(),
    duracionMin: 45,
    estado: 'CONFIRMADA',
    motivo: 'Control de crecimiento de los 6 años y certificado médico',
    motivoCancelacion: null,
    canceladaEn: null,
    canceladaPor: null,
    citaOrigenId: null,
    createdAt: new Date('2026-03-12').toISOString(),
  },
];

export const mockPayments: Pago[] = [
  {
    id: 'pay-001',
    organizacion_id: 'org-001',
    cita_id: 'apt-001',
    monto: 500,
    metodo: 'EFECTIVO',
    concepto: 'Consulta General - Dra. Elena Ruiz',
    estado: 'PAGADO',
    pagado_en: new Date().toISOString(),
    created_at: new Date().toISOString(),
  },
  {
    id: 'pay-002',
    organizacion_id: 'org-001',
    cita_id: 'apt-002',
    monto: 500,
    metodo: 'TRANSFERENCIA',
    concepto: 'Consulta General - Dra. Elena Ruiz',
    estado: 'PENDIENTE',
    created_at: new Date().toISOString(),
  },
];

/**
 * Notas de consulta del mock, con la forma de `NotaConsultaResponse` y sus ocho campos en orden.
 *
 * Son las filas que la pestaña de notas del expediente lee por paciente y rango: sin ellas, en
 * `pnpm dev` con mocks la pantalla se vería vacía (o con su error de lectura). La original está
 * cerrada y su corrección es una fila aparte enlazada por `correccionDe`, que es como las devuelve
 * el backend: una corrección nunca reescribe la nota corregida. La última queda en borrador para
 * poder ejercitar la edición en desarrollo.
 *
 * La cita es solo el ancla de la nota y la agenda de esta fixture cubre únicamente la jornada de
 * hoy, así que las notas apuntan a esas citas. Escribir una nota **nueva** sí exige una cita
 * `ATENDIDA`, y esa regla la aplica el adaptador, no la fixture.
 */
const DIA_MS = 86_400_000;
const haceDias = (dias: number) => new Date(Date.now() - DIA_MS * dias).toISOString();

export const mockNotasConsulta: NotaConsulta[] = [
  {
    id: 'note-001',
    citaId: 'apt-001',
    pacienteId: 'pac-001',
    autorId: 'usr-doc-1',
    contenido:
      'Paciente femenina de 38 años con cefalea holocraneana de tres días de evolución, EVA 6/10. ' +
      'Signos vitales estables y exploración sin hallazgos de alarma. Cefalea tensional primaria ' +
      'secundaria a estrés laboral. Se indica paracetamol 500 mg cada 8 h por tres días, hidratación ' +
      'abundante y reducción de pantallas.',
    cerradaEn: haceDias(5),
    correccionDe: null,
    createdAt: haceDias(5),
  },
  {
    id: 'note-002',
    citaId: 'apt-001',
    pacienteId: 'pac-001',
    autorId: 'usr-doc-1',
    contenido:
      'Corrección: el paracetamol se indica 500 mg cada 8 h sin exceder 3 g al día. Se agrega ' +
      'control en consulta si la cefalea persiste más de una semana.',
    cerradaEn: haceDias(4),
    correccionDe: 'note-001',
    createdAt: haceDias(4),
  },
  {
    id: 'note-003',
    citaId: 'apt-002',
    pacienteId: 'pac-002',
    autorId: 'usr-doc-1',
    contenido:
      'Revisión general por fatiga persistente. Se solicita biometría hemática y perfil tiroideo; ' +
      'se ajusta el tratamiento antihipertensivo en la próxima consulta.',
    cerradaEn: haceDias(2),
    correccionDe: null,
    createdAt: haceDias(2),
  },
  {
    id: 'note-004',
    citaId: 'apt-003',
    pacienteId: 'pac-003',
    autorId: 'usr-doc-2',
    contenido:
      'Control de crecimiento de los 6 años. Peso y talla en percentil 50, esquema de vacunación ' +
      'completo. Se expide certificado médico escolar.',
    cerradaEn: null,
    correccionDe: null,
    createdAt: haceDias(1),
  },
];

// ─────────────────────────────────────────
// DEMOSTRACIÓN, SIN BACKEND
// ─────────────────────────────────────────
// CIE-10, diagnósticos y prescripciones no tienen contrato ni endpoint en el backend: son la vista
// de demostración de la pantalla del expediente (S4). Solo existen aquí, para el mock de
// desarrollo, y no los consume ninguna ruta real.

export const mockCie10Catalog = [
  { codigo: 'G44.2', descripcion: 'Cefalea debida a tensión' },
  { codigo: 'I10', descripcion: 'Hipertensión esencial (primaria)' },
  { codigo: 'E11.9', descripcion: 'Diabetes mellitus tipo 2 sin mención de complicación' },
  { codigo: 'J00', descripcion: 'Rinofaringitis aguda [resfriado común]' },
  { codigo: 'K29.7', descripcion: 'Gastritis, no especificada' },
  { codigo: 'J02.9', descripcion: 'Faringitis aguda, no especificada' },
  { codigo: 'Z00.0', descripcion: 'Examen médico general' },
];

export const mockDiagnoses: Diagnostico[] = [
  {
    id: 'diag-001',
    paciente_id: 'pac-001',
    codigo_cie10: 'G44.2',
    descripcion: 'Cefalea tensional primaria',
    descripcion_cie10: 'Cefalea debida a tensión',
    tipo: 'PRINCIPAL',
    estado: 'ACTIVO',
    fecha_diagnostico: '2026-03-01',
    created_at: new Date().toISOString(),
  },
];

export const mockPrescriptions: Prescription[] = [
  {
    id: 'rx-001',
    organizacion_id: 'org-001',
    paciente_id: 'pac-001',
    medico_id: 'med-001',
    medicamento: 'Paracetamol',
    nombre_comercial: 'Tempra',
    dosis: '500 mg',
    via_administracion: 'Oral',
    frecuencia: 'Cada 8 horas',
    duracion: '3 días',
    instrucciones: 'Tomar después de los alimentos. Suspender al ceder el dolor.',
    activo: true,
    created_at: new Date().toISOString(),
  },
];
