import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from '@/lib/axios';
import type { Cita } from '@/features/citas/citas.types';

/**
 * El mock de citas, alineado al contrato real: las seis rutas del `CitaController`, la cita plana
 * en camelCase y un manejador propio para cancelar y reprogramar.
 *
 * La regresión que fija esto: antes, `POST /citas/{id}/cancelar` caía en la rama del alta y
 * **fabricaba una cita** con la misma petición. En desarrollo eso se veía como una fila nueva en el
 * calendario cada vez que alguien cancelaba.
 *
 * Los mocks solo se activan con el servidor de desarrollo y `VITE_USE_MOCKS` en 'true'.
 */

beforeEach(() => {
  vi.stubEnv('DEV', true);
  vi.stubEnv('VITE_USE_MOCKS', 'true');
});

afterEach(() => {
  vi.unstubAllEnvs();
});

const ORGANIZACION_ID = 'org-001';

/** Rango [hoy 00:00, mañana 00:00) en hora local: el tramo que pide la agenda al abrir. */
function rangoDeHoy(): { desde: string; hasta: string } {
  const inicio = new Date();
  inicio.setHours(0, 0, 0, 0);
  const fin = new Date(inicio);
  fin.setDate(fin.getDate() + 1);
  return { desde: inicio.toISOString(), hasta: fin.toISOString() };
}

/** Instante local dentro de `dias` días a las `hora`:00, en ISO. */
function dentroDeDias(dias: number, hora: number): string {
  const fecha = new Date();
  fecha.setDate(fecha.getDate() + dias);
  fecha.setHours(hora, 0, 0, 0);
  return fecha.toISOString();
}

/** Alta por el contrato real: sin duración y sin estado, que los pone el servidor. */
function altaEn(medicoId: string, fechaHora: string) {
  return api.post<Cita>(`/organizaciones/${ORGANIZACION_ID}/citas`, {
    pacienteId: 'pac-001',
    medicoId,
    consultorioId: 'room-101',
    fechaHora,
    motivo: 'Consulta de prueba',
  });
}

describe('mock de citas · agenda del médico', () => {
  it('devuelve el tramo pedido, plano y en camelCase', async () => {
    const { desde, hasta } = rangoDeHoy();

    const { status, data } = await api.get<Cita[]>('/medicos/med-001/citas', {
      params: { desde, hasta },
    });

    expect(status).toBe(200);
    expect(data.map((cita) => cita.id)).toEqual(expect.arrayContaining(['apt-001', 'apt-002']));
    expect(data.every((cita) => cita.medicoId === 'med-001')).toBe(true);

    // Contrato plano: identificadores y camelCase, sin las entidades del mock viejo.
    expect(data[0]).toHaveProperty('pacienteId');
    expect(data[0]).toHaveProperty('duracionMin');
    expect(data[0]).not.toHaveProperty('paciente');
    expect(data[0]).not.toHaveProperty('fecha_hora');
  });

  it('rechaza la agenda sin rango: los dos extremos son obligatorios', async () => {
    await expect(api.get('/medicos/med-001/citas')).rejects.toMatchObject({
      response: { status: 400 },
    });
  });
});

describe('mock de citas · cambio de estado', () => {
  it('no cancela por el cambio de estado', async () => {
    await expect(api.patch('/citas/apt-001/estado', { estado: 'CANCELADA' })).rejects.toMatchObject({
      response: { status: 400 },
    });
  });

  it('el alta nace sin confirmar y ATENDIDA en el futuro responde 409 con el mensaje del backend', async () => {
    const { status, data: creada } = await altaEn('med-001', dentroDeDias(2, 9));

    expect(status).toBe(201);
    expect(creada.estado).toBe('SIN_CONFIRMAR');
    expect(creada.duracionMin).toBeGreaterThan(0);

    const { data: confirmada } = await api.patch<Cita>(`/citas/${creada.id}/estado`, {
      estado: 'CONFIRMADA',
    });
    expect(confirmada.estado).toBe('CONFIRMADA');

    await expect(
      api.patch(`/citas/${creada.id}/estado`, { estado: 'ATENDIDA' }),
    ).rejects.toMatchObject({
      response: {
        status: 409,
        data: { mensaje: expect.stringContaining('todavía no ha empezado') },
      },
    });
  });
});

describe('mock de citas · cancelación', () => {
  it('cancela la misma cita, con motivo, fecha y categoría, sin fabricar una nueva', async () => {
    const { desde, hasta } = rangoDeHoy();
    const antes = await api.get<Cita[]>('/medicos/med-001/citas', { params: { desde, hasta } });

    const { status, data: cancelada } = await api.post<Cita>('/citas/apt-002/cancelar', {
      motivo: 'La paciente pidió moverla',
    });

    expect(status).toBe(200);
    expect(cancelada.id).toBe('apt-002');
    expect(cancelada.estado).toBe('CANCELADA');
    expect(cancelada.motivoCancelacion).toBe('La paciente pidió moverla');
    expect(cancelada.canceladaEn).toBeTruthy();
    expect(['PACIENTE', 'ADMIN', 'MEDICO', 'RECEPCIONISTA']).toContain(cancelada.canceladaPor);

    const despues = await api.get<Cita[]>('/medicos/med-001/citas', { params: { desde, hasta } });
    expect(despues.data.map((cita) => cita.id).sort()).toEqual(
      antes.data.map((cita) => cita.id).sort(),
    );
  });
});

describe('mock de citas · reprogramación', () => {
  it('crea la cita nueva enlazada al origen y deja la original REAGENDADA', async () => {
    const { data: original } = await altaEn('med-002', dentroDeDias(2, 12));

    const { status, data: nueva } = await api.post<Cita>(`/citas/${original.id}/reprogramar`, {
      fechaHora: dentroDeDias(2, 13),
      consultorioId: 'room-102',
    });

    expect(status).toBe(201);
    expect(nueva.id).not.toBe(original.id);
    expect(nueva.citaOrigenId).toBe(original.id);
    expect(nueva.estado).toBe('SIN_CONFIRMAR');
    expect(nueva.pacienteId).toBe(original.pacienteId);
    expect(nueva.medicoId).toBe(original.medicoId);

    const { data: originalDespues } = await api.get<Cita>(`/citas/${original.id}`);
    expect(originalDespues.estado).toBe('REAGENDADA');
  });
});
