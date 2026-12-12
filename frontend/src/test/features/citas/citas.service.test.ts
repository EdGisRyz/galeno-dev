import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { AxiosResponse } from 'axios';
import { api } from '@/lib/axios';
import { citasService } from '@/features/citas/citas.service';
import type {
  AltaDeCitaRequest,
  CambioDeEstadoDeCitaRequest,
  CancelacionDeCitaRequest,
  Cita,
  ReprogramacionDeCitaRequest,
} from '@/features/citas/citas.types';

/**
 * F8 · el contrato HTTP del cliente de citas.
 *
 * Lo que esta prueba sujeta es la única cosa que ni el adaptador de mocks ni las pantallas pueden
 * afirmar: que `citasService` llame a **la ruta exacta**, con **el verbo exacto** y con los
 * **nombres exactos** de los parámetros y del cuerpo. Un `paciente_id` o un `/citas/agenda` pasan
 * inadvertidos en cualquier otra prueba —la pantalla sigue pintando, el mock sigue respondiendo— y
 * rompen en producción contra el `CitaController`.
 *
 * `@/lib/axios` está simulado: aquí no se prueba el transporte (interceptores, base, Bearer) sino
 * lo que el servicio le pide. Cada caso comprueba además que la respuesta del backend vuelve
 * **tal cual**, por identidad (`toBe`), porque el servicio no transforma ni completa nada.
 *
 * El orden de las aserciones es deliberado: primero la llamada, después la respuesta. Así, cuando
 * el contrato se tuerce, el fallo nombra la ruta o el parámetro que cambió.
 */

vi.mock('@/lib/axios', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    patch: vi.fn(),
    delete: vi.fn(),
  },
  // La instancia real conecta la sesión al cargarse; aquí no hay red que conectar.
  conectarSesionHttp: vi.fn(),
}));

const getMock = vi.mocked(api.get);
const postMock = vi.mocked(api.post);
const patchMock = vi.mocked(api.patch);
const putMock = vi.mocked(api.put);
const deleteMock = vi.mocked(api.delete);

const ORGANIZACION_ID = 'org-001';
const PACIENTE_ID = 'pac-0001';
const MEDICO_ID = 'med-0001';
const CONSULTORIO_ID = 'con-0001';
const CITA_ID = 'apt-0001';

/** Con desplazamiento explícito, como el backend: es el caso que obliga a mandarlo como `params`. */
const DESDE = '2026-03-01T00:00:00.000-06:00';
const HASTA = '2026-03-08T00:00:00.000-06:00';
const FECHA_HORA = '2026-03-12T16:00:00.000-06:00';
const NUEVA_FECHA_HORA = '2026-03-19T16:00:00.000-06:00';

/** `CitaResponse` completa: si la respuesta se transformara, dejaría de ser este objeto. */
const CITA: Cita = {
  id: CITA_ID,
  organizacionId: ORGANIZACION_ID,
  pacienteId: PACIENTE_ID,
  medicoId: MEDICO_ID,
  consultorioId: CONSULTORIO_ID,
  fechaHora: FECHA_HORA,
  duracionMin: 30,
  estado: 'CONFIRMADA',
  motivo: 'Dolor lumbar',
  motivoCancelacion: null,
  canceladaEn: null,
  canceladaPor: null,
  citaOrigenId: null,
  createdAt: '2026-03-01T10:00:00.000Z',
};

function respuestaCon<T>(data: T): AxiosResponse<T> {
  return { data } as AxiosResponse<T>;
}

beforeEach(() => {
  // Todos los verbos responden algo: si el servicio usara el verbo equivocado, la prueba debe
  // fallar en la aserción del contrato y no en un `undefined` que se lleve por delante el mensaje.
  getMock.mockResolvedValue(respuestaCon(CITA));
  postMock.mockResolvedValue(respuestaCon(CITA));
  patchMock.mockResolvedValue(respuestaCon(CITA));
  putMock.mockResolvedValue(respuestaCon(CITA));
  deleteMock.mockResolvedValue(respuestaCon(CITA));
});

describe('citasService · contrato del CitaController', () => {
  it('listarAgenda: GET /medicos/{medicoId}/citas con desde y hasta en params', async () => {
    const agenda = [CITA];
    getMock.mockResolvedValue(respuestaCon(agenda));

    const peticion = citasService.listarAgenda(MEDICO_ID, DESDE, HASTA);

    expect(getMock).toHaveBeenCalledTimes(1);
    expect(getMock).toHaveBeenCalledWith(`/medicos/${MEDICO_ID}/citas`, {
      params: { desde: DESDE, hasta: HASTA },
    });
    await expect(peticion).resolves.toBe(agenda);
  });

  it('buscarPorId: GET /citas/{id}, sin parámetros', async () => {
    const peticion = citasService.buscarPorId(CITA_ID);

    expect(getMock).toHaveBeenCalledTimes(1);
    // Con un solo argumento: el ítem es plano y no lleva consulta.
    expect(getMock).toHaveBeenCalledWith(`/citas/${CITA_ID}`);
    await expect(peticion).resolves.toBe(CITA);
  });

  it('crear: POST /organizaciones/{organizacionId}/citas con los cinco campos del alta', async () => {
    const alta: AltaDeCitaRequest = {
      pacienteId: PACIENTE_ID,
      medicoId: MEDICO_ID,
      consultorioId: CONSULTORIO_ID,
      fechaHora: FECHA_HORA,
      motivo: 'Dolor lumbar',
    };
    // El cuerpo es el contrato: cinco campos en camelCase, sin `duracionMin` ni `estado`.
    expect(Object.keys(alta)).toEqual([
      'pacienteId',
      'medicoId',
      'consultorioId',
      'fechaHora',
      'motivo',
    ]);

    const peticion = citasService.crear(ORGANIZACION_ID, alta);

    expect(postMock).toHaveBeenCalledTimes(1);
    expect(postMock).toHaveBeenCalledWith(`/organizaciones/${ORGANIZACION_ID}/citas`, alta);
    await expect(peticion).resolves.toBe(CITA);
  });

  it('cambiarEstado: PATCH /citas/{id}/estado con el estado', async () => {
    const cambio: CambioDeEstadoDeCitaRequest = { estado: 'NO_ASISTIO' };
    const conEstadoNuevo: Cita = { ...CITA, estado: 'NO_ASISTIO' };
    patchMock.mockResolvedValue(respuestaCon(conEstadoNuevo));

    const peticion = citasService.cambiarEstado(CITA_ID, cambio);

    expect(patchMock).toHaveBeenCalledTimes(1);
    expect(patchMock).toHaveBeenCalledWith(`/citas/${CITA_ID}/estado`, cambio);
    // La cancelación tiene su propia operación: este verbo no debe usarse para otra cosa.
    expect(postMock).not.toHaveBeenCalled();
    await expect(peticion).resolves.toBe(conEstadoNuevo);
  });

  it('cancelar: POST /citas/{id}/cancelar con el motivo', async () => {
    const cancelacion: CancelacionDeCitaRequest = { motivo: 'El paciente reprogramó por viaje.' };
    const cancelada: Cita = {
      ...CITA,
      estado: 'CANCELADA',
      motivoCancelacion: cancelacion.motivo,
      canceladaEn: '2026-03-09T12:00:00.000Z',
      canceladaPor: 'PACIENTE',
    };
    postMock.mockResolvedValue(respuestaCon(cancelada));

    const peticion = citasService.cancelar(CITA_ID, cancelacion);

    expect(postMock).toHaveBeenCalledTimes(1);
    expect(postMock).toHaveBeenCalledWith(`/citas/${CITA_ID}/cancelar`, cancelacion);
    expect(patchMock).not.toHaveBeenCalled();
    await expect(peticion).resolves.toBe(cancelada);
  });

  it('reprogramar: POST /citas/{id}/reprogramar con fechaHora y consultorioId', async () => {
    const reprogramacion: ReprogramacionDeCitaRequest = {
      fechaHora: NUEVA_FECHA_HORA,
      consultorioId: 'con-0002',
    };
    // Paciente, médico y motivo los copia el servidor: no viajan en el cuerpo.
    expect(Object.keys(reprogramacion)).toEqual(['fechaHora', 'consultorioId']);
    const nueva: Cita = {
      ...CITA,
      id: 'apt-0002',
      fechaHora: NUEVA_FECHA_HORA,
      consultorioId: 'con-0002',
      citaOrigenId: CITA_ID,
    };
    postMock.mockResolvedValue(respuestaCon(nueva));

    const peticion = citasService.reprogramar(CITA_ID, reprogramacion);

    expect(postMock).toHaveBeenCalledTimes(1);
    expect(postMock).toHaveBeenCalledWith(`/citas/${CITA_ID}/reprogramar`, reprogramacion);
    await expect(peticion).resolves.toBe(nueva);
  });
});
