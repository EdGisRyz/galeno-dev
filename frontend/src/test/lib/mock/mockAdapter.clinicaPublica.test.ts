import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from '@/lib/axios';
import {
  mockClinicRooms,
  mockDoctorSchedules,
  mockDoctors,
  mockOrganization,
} from '@/lib/mock/mockData';
import { clinicaPublicaService } from '@/features/clinica-publica/clinicaPublica.service';
import type { MedicoPublico } from '@/features/clinica-publica/clinicaPublica.service';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';

/**
 * F11 · el contrato del **adaptador** para el directorio público, que hasta ahora nadie ejercitaba.
 *
 * La prueba de pantalla del 404 (`ClinicaPublicaPage.sin-directorio.test.tsx`) sustituye la
 * instancia HTTP, así que fija el contrato del servicio —qué hace con un 404— pero no el del
 * adaptador: si alguien cambia la forma de la respuesta o retira uno de los dos manejadores, solo
 * se notaba abriendo `pnpm dev` con mocks.
 *
 * Aquí se habla con la instancia real (`@/lib/axios`) y el adaptador simulado responde de verdad.
 * Esa es la diferencia que hace falta: las dos rutas siguientes solo existen en `mockAdapter.ts`,
 * porque ningún GET de organizaciones ni de médicos es público en el backend.
 */

const ORGANIZACION_ID = mockOrganization.id;
const RUTA_CLINICA = `/publico/clinicas/${ORGANIZACION_ID}`;
const RUTA_MEDICOS = `${RUTA_CLINICA}/medicos`;

/** Id que no existe en el mock: sirve para los dos desenlaces que la pantalla distingue. */
const ORGANIZACION_INEXISTENTE = 'org-000-no-existe';

beforeEach(() => {
  vi.stubEnv('DEV', true);
  vi.stubEnv('VITE_USE_MOCKS', 'true');
});

afterEach(() => {
  vi.unstubAllEnvs();
});

describe('mockAdapter · GET /publico/clinicas/{id}', () => {
  it('responde la clínica con la forma que declara el cliente (Organizacion)', async () => {
    const { data, status } = await api.get<Organizacion>(RUTA_CLINICA);

    expect(status).toBe(200);
    expect(data.id).toBe(ORGANIZACION_ID);
    expect(data.nombre).toBe(mockOrganization.nombre);
    expect(data.plan).toBe(mockOrganization.plan);
    expect(data.activo).toBe(true);
    expect(typeof data.createdAt).toBe('string');
  });

  it('un id inexistente responde 404, no un objeto vacío con 200', async () => {
    // El servicio traduce un 404 a «Clínica no encontrada» (`obtenerDirectorio` → `null`). Si el
    // adaptador devolviera 200 con un cuerpo vacío, la pantalla pintaría una clínica sin nombre.
    const { data, status } = await api.get<Record<string, unknown>>(
      `/publico/clinicas/${ORGANIZACION_INEXISTENTE}`,
      { validateStatus: () => true },
    );

    expect(status).toBe(404);
    expect(data).not.toHaveProperty('id');
    expect(data).not.toHaveProperty('nombre');
  });

  it('el 404 del adaptador llega al cliente como «no existe», no como error de carga', async () => {
    // Sin `validateStatus` en la prueba: la opción la pone el servicio, que es quien la declara.
    // Así se fija el acoplamiento real entre adaptador y servicio, con la instancia de verdad.
    await expect(clinicaPublicaService.obtenerDirectorio(ORGANIZACION_INEXISTENTE)).resolves.toBeNull();
  });

  it('con un id existente el servicio arma el directorio con la clínica y sus médicos', async () => {
    const directorio = await clinicaPublicaService.obtenerDirectorio(ORGANIZACION_ID);

    expect(directorio?.organizacion.id).toBe(ORGANIZACION_ID);
    expect(directorio?.medicos.map((m) => m.id)).toEqual(
      mockDoctors.filter((m) => m.organizacionId === ORGANIZACION_ID && m.activo).map((m) => m.id),
    );
  });
});

describe('mockAdapter · GET /publico/clinicas/{id}/medicos', () => {
  it('devuelve la lista con los campos que declara MedicoPublico', async () => {
    const { data, status } = await api.get<MedicoPublico[]>(RUTA_MEDICOS);

    expect(status).toBe(200);
    expect(data.length).toBeGreaterThan(0);

    for (const medico of data) {
      expect(medico.organizacionId).toBe(ORGANIZACION_ID);
      expect(typeof medico.id).toBe('string');
      expect(typeof medico.nombre).toBe('string');
      expect(typeof medico.consultorioId).toBe('string');
      expect(medico.activo).toBe(true);
      // Los dos campos que el adaptador agrega sobre `Medico`.
      expect(Array.isArray(medico.horarios)).toBe(true);
      expect(typeof medico.consultorio).toBe('string');
    }
  });

  it('cada médico lleva sus horarios, con la forma de HorarioMedico', async () => {
    const { data } = await api.get<MedicoPublico[]>(RUTA_MEDICOS);

    const elena = data.find((m) => m.id === 'med-001');
    expect(elena).toBeDefined();
    expect(elena?.horarios.map((h) => h.id)).toEqual(
      mockDoctorSchedules.filter((h) => h.medicoId === 'med-001').map((h) => h.id),
    );

    for (const horario of elena?.horarios ?? []) {
      expect(horario.medicoId).toBe('med-001');
      expect(typeof horario.consultorioNombre).toBe('string');
      expect(typeof horario.diaSemana).toBe('number');
      expect(horario.horaInicio).toMatch(/^\d{2}:\d{2}:\d{2}$/);
      expect(horario.horaFin).toMatch(/^\d{2}:\d{2}:\d{2}$/);
      expect([20, 30, 45, 60]).toContain(horario.duracionConsulta);
    }
  });

  it('el consultorio es el nombre del consultorio asignado, no su id', async () => {
    const { data } = await api.get<MedicoPublico[]>(RUTA_MEDICOS);

    for (const medico of data) {
      expect(medico.consultorio).toBe(
        mockClinicRooms.find((c) => c.id === medico.consultorioId)?.nombre,
      );
    }
  });

  it('una clínica sin médicos devuelve una lista vacía, no un error', async () => {
    // La pantalla pinta «sin médicos» con un arreglo vacío; un 404 o un rechazo aquí sería un
    // fallo de carga. Se usa un id sin médicos para fijar el desenlace sin inventar datos.
    const { data, status } = await api.get<MedicoPublico[]>(
      `/publico/clinicas/${ORGANIZACION_INEXISTENTE}/medicos`,
    );

    expect(status).toBe(200);
    expect(data).toEqual([]);
  });

  it('la lista de médicos nunca responde 404, aunque la clínica no exista', async () => {
    // Asimetría deliberada entre las dos rutas, en el lado del adaptador: el 404 es de la clínica y
    // la lista contesta siempre con un arreglo. El servicio conserva la otra mitad de la asimetría
    // (un 404 o un rechazo de la lista sí es un fallo de carga); esa mitad la fija la prueba de
    // pantalla, porque el adaptador no tiene rama de error para esta ruta.
    const clinica = await api.get(`/publico/clinicas/${ORGANIZACION_INEXISTENTE}`, {
      validateStatus: () => true,
    });
    const medicos = await api.get(RUTA_MEDICOS, { validateStatus: () => true });

    expect(clinica.status).toBe(404);
    expect(medicos.status).toBe(200);
  });
});
