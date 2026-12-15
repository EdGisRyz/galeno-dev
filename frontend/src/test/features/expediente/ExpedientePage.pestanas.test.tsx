import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { AxiosResponse } from 'axios';
import { api } from '@/lib/axios';
import { ExpedientePage } from '@/features/expediente/ExpedientePage';
import type { Cita } from '@/features/citas/citas.types';
import type { NotaConsulta } from '@/features/expediente/expediente.types';
import type { HistoriaClinica } from '@/features/expediente/historiaClinica.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import { useAuthStore } from '@/store/auth.store';
import { renderConQueryClient } from '@/test/testUtils';

/**
 * F6 · las pestañas del expediente se cargan por separado.
 *
 * "Consulta" lee la cita atendida de hoy (vía la agenda) y sus propias notas por cita;
 * "Consultas Anteriores" lee el historial del paciente. Son hooks y claves de consulta distintas,
 * así que el fallo de una lectura no debe vaciar la otra pestaña.
 */

vi.mock('@/lib/axios', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    patch: vi.fn(),
    delete: vi.fn(),
  },
  conectarSesionHttp: vi.fn(),
}));

const getMock = vi.mocked(api.get);

const ORGANIZACION_ID = 'org-001';
const MEDICO_ID = 'med-0001';
const PACIENTE_ID = 'pac-0001';
const CITA_ID = 'apt-0001';

const RUTA_PACIENTES = `/organizaciones/${ORGANIZACION_ID}/pacientes?incluirInactivos=true`;
const RUTA_MEDICOS = `/organizaciones/${ORGANIZACION_ID}/medicos?incluirInactivos=true`;
const RUTA_ORGANIZACION = `/organizaciones/${ORGANIZACION_ID}`;
const RUTA_HISTORIAL = `/pacientes/${PACIENTE_ID}/notas`;
const RUTA_AGENDA = `/medicos/${MEDICO_ID}/citas`;
const RUTA_NOTAS_DE_LA_CITA = `/citas/${CITA_ID}/notas`;
const RUTA_HISTORIA_CLINICA = `/pacientes/${PACIENTE_ID}/historia-clinica`;

const PACIENTE: Paciente = {
  id: PACIENTE_ID,
  organizacionId: ORGANIZACION_ID,
  nombre: 'María del Carmen Sánchez',
  telefono: '951-234-5678',
  fechaNacimiento: '1988-05-14',
  sexo: 'F',
  email: 'carmen.sanchez@email.com',
  notas: null,
  activo: true,
  createdAt: '2026-02-10T10:00:00.000Z',
  curp: 'SAGC880514MOCMRL09',
  ocupacion: null,
  domicilio: null,
  nombreResponsable: null,
  telefonoResponsable: null,
  parentesco: null,
};

const CITA_ATENDIDA: Cita = {
  id: CITA_ID,
  organizacionId: ORGANIZACION_ID,
  pacienteId: PACIENTE_ID,
  medicoId: MEDICO_ID,
  consultorioId: 'con-0001',
  fechaHora: '2026-03-10T15:00:00.000Z',
  duracionMin: 30,
  estado: 'ATENDIDA',
  canceladaPor: null,
  createdAt: '2026-03-01T10:00:00.000Z',
};

const NOTA_DEL_HISTORIAL: NotaConsulta = {
  id: 'nota-0001',
  citaId: 'apt-9999',
  pacienteId: PACIENTE_ID,
  autorId: 'usr-doc-1',
  contenido: 'Control de presión arterial en consulta.',
  tallaCm: null,
  pesoKg: null,
  temperaturaC: null,
  taSistolica: null,
  taDiastolica: null,
  frecuenciaCardiaca: null,
  frecuenciaRespiratoria: null,
  diagnosticoCie10: null,
  diagnosticoCie10Descripcion: null,
  diagnosticoTexto: 'Hipertensión arterial sistémica',
  tratamiento: 'Control en dos semanas.',
  cerradaEn: '2026-03-10T17:00:00.000Z',
  correccionDe: null,
  createdAt: '2026-03-10T16:30:00.000Z',
};

const HISTORIA_CLINICA_VACIA: HistoriaClinica = {
  pacienteId: PACIENTE_ID,
  antecedentesHeredofamiliares: null,
  antecedentesPersonalesPatologicos: null,
  antecedentesPersonalesNoPatologicos: null,
  autorId: null,
  actualizadaEn: null,
};

function respuestaCon<T>(data: T): AxiosResponse<T> {
  return { data } as AxiosResponse<T>;
}

/** Rechazo HTTP con la forma que leen `resumenDeErrorHttp` y `mensajeDelBackend`. */
function rechazoHttp(url: string, estado: number, mensaje: string): Error {
  return Object.assign(new Error(`Request failed with status code ${estado}`), {
    config: { method: 'get', url },
    response: { status: estado, data: { codigo: estado, error: 'Service Unavailable', mensaje } },
  });
}

/** Rutas comunes a toda la pantalla; cada prueba decide qué responden la agenda y el historial. */
function responderDirectorio(opciones: {
  agenda: () => Promise<AxiosResponse<Cita[]>>;
  historial: () => Promise<AxiosResponse<NotaConsulta[]>>;
}) {
  getMock.mockImplementation((url) => {
    if (url === RUTA_PACIENTES) return Promise.resolve(respuestaCon<Paciente[]>([PACIENTE]));
    if (url === RUTA_MEDICOS) {
      return Promise.resolve(
        respuestaCon([
          {
            id: MEDICO_ID,
            organizacionId: ORGANIZACION_ID,
            consultorioId: 'con-0001',
            nombre: 'Dra. Elena Ruiz Morales',
            especialidad: 'Medicina General',
            cedula: 'CED-10928374',
            telefono: '951-111-2233',
            tarifaBase: 500,
            activo: true,
          },
        ]),
      );
    }
    if (url === RUTA_ORGANIZACION) {
      return Promise.resolve(
        respuestaCon({
          id: ORGANIZACION_ID,
          nombre: 'Clínica San Rafael',
          plan: 'CLINICA',
          activo: true,
          createdAt: '2026-01-01T00:00:00.000Z',
        }),
      );
    }
    if (url === RUTA_AGENDA) return opciones.agenda();
    if (url === RUTA_HISTORIAL) return opciones.historial();
    if (url === RUTA_NOTAS_DE_LA_CITA) return Promise.resolve(respuestaCon<NotaConsulta[]>([]));
    if (url === RUTA_HISTORIA_CLINICA) return Promise.resolve(respuestaCon(HISTORIA_CLINICA_VACIA));
    return Promise.reject(new Error(`URL inesperada: ${url}`));
  });
}

beforeEach(() => {
  useAuthStore.setState({
    accessToken: null,
    user: {
      id: 'usr-doc-1',
      email: 'dra.elena@sanrafael.com',
      role: 'MEDICO',
      tenantId: ORGANIZACION_ID,
      medicoId: MEDICO_ID,
    },
    isAuthenticated: true,
    inicializando: false,
    tenantSlug: ORGANIZACION_ID,
    lastActivity: Date.now(),
    showInactivityWarning: false,
  });
});

async function elegirPaciente() {
  const selector = await screen.findByLabelText('Paciente');
  await waitFor(() =>
    expect(within(selector).getByRole('option', { name: PACIENTE.nombre })).toBeInTheDocument(),
  );
  fireEvent.change(selector, { target: { value: PACIENTE_ID } });
}

async function irAConsultasAnteriores() {
  fireEvent.click(await screen.findByRole('button', { name: 'Consultas Anteriores' }));
}

describe('ExpedientePage · pestañas independientes', () => {
  it('sin cita atendida hoy, "Consulta" lo explica y "Consultas Anteriores" sigue mostrando el historial', async () => {
    responderDirectorio({
      agenda: () => Promise.resolve(respuestaCon<Cita[]>([])),
      historial: () => Promise.resolve(respuestaCon([NOTA_DEL_HISTORIAL])),
    });

    renderConQueryClient(<ExpedientePage />);
    await elegirPaciente();

    expect(
      await screen.findByText(/No hay una cita atendida de este paciente para documentar/i),
    ).toBeInTheDocument();

    await irAConsultasAnteriores();
    expect(await screen.findByText(NOTA_DEL_HISTORIAL.contenido)).toBeInTheDocument();
  });

  it('un fallo en el historial de "Consultas Anteriores" no vacía la pestaña "Consulta"', async () => {
    responderDirectorio({
      agenda: () => Promise.resolve(respuestaCon<Cita[]>([CITA_ATENDIDA])),
      historial: () =>
        Promise.reject(rechazoHttp(RUTA_HISTORIAL, 503, 'El historial no está disponible.')),
    });

    renderConQueryClient(<ExpedientePage />);
    await elegirPaciente();

    // La pestaña Consulta carga con normalidad: su propia nota-por-cita no depende del historial.
    expect(await screen.findByLabelText(/Padecimiento actual/i)).toBeInTheDocument();

    await irAConsultasAnteriores();
    expect(await screen.findByText('El historial no está disponible.')).toBeInTheDocument();
  });
});
