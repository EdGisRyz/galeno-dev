import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { AxiosResponse } from 'axios';
import { api } from '@/lib/axios';
import { expedienteService } from '@/features/expediente/expediente.service';
import type {
  CorreccionNotaRequest,
  NotaConsulta,
  NotaConsultaRequest,
} from '@/features/expediente/expediente.types';

/**
 * F8 · el contrato HTTP del cliente del expediente.
 *
 * Las siete rutas del `NotaConsultaController`, con el verbo y el lugar exacto de cada parámetro.
 * Lo que aquí se fija no lo puede fijar ninguna otra prueba: el adaptador de mocks responde a lo
 * que le pidan y la pantalla pinta lo que reciba, así que un `/expediente/notas` o un `paciente_id`
 * seguirían verdes en toda la suite y fallarían contra el backend.
 *
 * Los dos casos que más caro salen si se tuercen tienen su aserción propia:
 *   - el historial por paciente exige `desde`/`hasta` **en `params`**, no en la ruta (el
 *     desplazamiento `+06:00` sin codificar se leería como un espacio y el rango no acotaría nada);
 *   - los tres cuerpos llevan un único campo, `contenido`.
 *
 * `@/lib/axios` está simulado: no se prueba el transporte sino lo que el servicio le pide, y que
 * la respuesta vuelva tal cual (`toBe`, por identidad). El orden es el mismo que en las citas:
 * primero la llamada —para que el fallo nombre la ruta o el parámetro— y después la respuesta.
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
const postMock = vi.mocked(api.post);
const putMock = vi.mocked(api.put);
const patchMock = vi.mocked(api.patch);
const deleteMock = vi.mocked(api.delete);

const PACIENTE_ID = 'pac-0001';
const CITA_ID = 'apt-0001';
const NOTA_ID = 'nota-0001';

/** Con desplazamiento explícito, como el backend: es el caso que obliga a mandarlo como `params`. */
const DESDE = '2021-03-11T00:00:00.000-06:00';
const HASTA = '2026-03-11T00:00:00.000-06:00';
const CONTENIDO = 'Control de presión arterial en consulta.';

const DIAGNOSTICO_TEXTO = 'Hipertensión arterial sistémica, control subóptimo';
const TRATAMIENTO = 'Se mantiene antihipertensivo actual; control en dos semanas.';

/** `NotaConsultaResponse` con sus veinte campos: el contrato tal cual llega. */
const NOTA: NotaConsulta = {
  id: NOTA_ID,
  citaId: CITA_ID,
  pacienteId: PACIENTE_ID,
  autorId: 'usr-doc-1',
  autorNombre: 'Dra. Elena Ruiz',
  contenido: CONTENIDO,
  tallaCm: null,
  pesoKg: null,
  temperaturaC: null,
  taSistolica: null,
  taDiastolica: null,
  frecuenciaCardiaca: null,
  frecuenciaRespiratoria: null,
  diagnosticoCie10: null,
  diagnosticoCie10Descripcion: null,
  diagnosticoTexto: DIAGNOSTICO_TEXTO,
  tratamiento: TRATAMIENTO,
  cerradaEn: null,
  correccionDe: null,
  createdAt: '2026-03-10T16:30:00.000Z',
};

function respuestaCon<T>(data: T): AxiosResponse<T> {
  return { data } as AxiosResponse<T>;
}

beforeEach(() => {
  // Todos los verbos responden una nota: si el servicio usara el verbo equivocado, la prueba debe
  // fallar en la aserción del contrato y no en un `undefined` que se lleve por delante el mensaje.
  getMock.mockResolvedValue(respuestaCon(NOTA));
  postMock.mockResolvedValue(respuestaCon(NOTA));
  putMock.mockResolvedValue(respuestaCon(NOTA));
  patchMock.mockResolvedValue(respuestaCon(NOTA));
  deleteMock.mockResolvedValue(respuestaCon(NOTA));
});

describe('expedienteService · contrato del NotaConsultaController', () => {
  it('crearNota: POST /citas/{citaId}/notas con el contenido, el diagnóstico y el tratamiento', async () => {
    const alta: NotaConsultaRequest = {
      contenido: CONTENIDO,
      diagnosticoTexto: DIAGNOSTICO_TEXTO,
      tratamiento: TRATAMIENTO,
    };
    expect(Object.keys(alta)).toEqual(['contenido', 'diagnosticoTexto', 'tratamiento']);

    const peticion = expedienteService.crearNota(CITA_ID, alta);

    expect(postMock).toHaveBeenCalledTimes(1);
    expect(postMock).toHaveBeenCalledWith(`/citas/${CITA_ID}/notas`, alta);
    await expect(peticion).resolves.toBe(NOTA);
  });

  it('listarPorCita: GET /citas/{citaId}/notas, sin parámetros', async () => {
    const notas = [NOTA];
    getMock.mockResolvedValue(respuestaCon(notas));

    const peticion = expedienteService.listarPorCita(CITA_ID);

    expect(getMock).toHaveBeenCalledTimes(1);
    expect(getMock).toHaveBeenCalledWith(`/citas/${CITA_ID}/notas`);
    await expect(peticion).resolves.toBe(notas);
  });

  it('buscarPorId: GET /notas/{id}, sin parámetros', async () => {
    const peticion = expedienteService.buscarPorId(NOTA_ID);

    expect(getMock).toHaveBeenCalledTimes(1);
    expect(getMock).toHaveBeenCalledWith(`/notas/${NOTA_ID}`);
    await expect(peticion).resolves.toBe(NOTA);
  });

  it('listarPorPaciente: GET /pacientes/{pacienteId}/notas con desde y hasta en params', async () => {
    const historial = [NOTA];
    getMock.mockResolvedValue(respuestaCon(historial));

    const peticion = expedienteService.listarPorPaciente(PACIENTE_ID, DESDE, HASTA);

    expect(getMock).toHaveBeenCalledTimes(1);
    // La ruta no lleva cadena de consulta: los dos extremos viajan como `params` para que axios
    // codifique el `+` del desplazamiento. Si se concatenaran a la ruta, esta aserción falla.
    expect(getMock).toHaveBeenCalledWith(`/pacientes/${PACIENTE_ID}/notas`, {
      params: { desde: DESDE, hasta: HASTA },
    });
    await expect(peticion).resolves.toBe(historial);
  });

  it('actualizar: PUT /notas/{id} con el contenido, el diagnóstico y el tratamiento', async () => {
    const cambio: NotaConsultaRequest = {
      contenido: 'Control de presión arterial. Tensión 120/80.',
      diagnosticoTexto: DIAGNOSTICO_TEXTO,
      tratamiento: TRATAMIENTO,
    };
    expect(Object.keys(cambio)).toEqual(['contenido', 'diagnosticoTexto', 'tratamiento']);
    const actualizada: NotaConsulta = { ...NOTA, contenido: cambio.contenido };
    putMock.mockResolvedValue(respuestaCon(actualizada));

    const peticion = expedienteService.actualizar(NOTA_ID, cambio);

    expect(putMock).toHaveBeenCalledTimes(1);
    expect(putMock).toHaveBeenCalledWith(`/notas/${NOTA_ID}`, cambio);
    // El alta cuelga de la cita; la edición no: son rutas distintas.
    expect(postMock).not.toHaveBeenCalled();
    await expect(peticion).resolves.toBe(actualizada);
  });

  it('cerrar: POST /notas/{id}/cerrar, sin cuerpo', async () => {
    const cerrada: NotaConsulta = { ...NOTA, cerradaEn: '2026-03-10T17:00:00.000Z' };
    postMock.mockResolvedValue(respuestaCon(cerrada));

    const peticion = expedienteService.cerrar(NOTA_ID);

    expect(postMock).toHaveBeenCalledTimes(1);
    // Con un solo argumento: el cierre no lleva cuerpo y añadirlo lo alejaría del contrato.
    expect(postMock).toHaveBeenCalledWith(`/notas/${NOTA_ID}/cerrar`);
    await expect(peticion).resolves.toBe(cerrada);
  });

  it('corregir: POST /notas/{id}/correcciones con el contenido de la corrección', async () => {
    const correccion: CorreccionNotaRequest = {
      contenido: 'Se corrige la dosis: 5 mg cada 12 horas.',
    };
    expect(Object.keys(correccion)).toEqual(['contenido']);
    const filaNueva: NotaConsulta = {
      ...NOTA,
      id: 'nota-0002',
      contenido: correccion.contenido,
      cerradaEn: '2026-03-11T09:00:00.000Z',
      correccionDe: NOTA_ID,
    };
    postMock.mockResolvedValue(respuestaCon(filaNueva));

    const peticion = expedienteService.corregir(NOTA_ID, correccion);

    expect(postMock).toHaveBeenCalledTimes(1);
    expect(postMock).toHaveBeenCalledWith(`/notas/${NOTA_ID}/correcciones`, correccion);
    await expect(peticion).resolves.toBe(filaNueva);
  });
});
