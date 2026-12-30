import { useState } from 'react';
import { Alert, Button, Card, CardContent, Select } from '@/components/ui';
import { Download, Lock, Plus, Save } from 'lucide-react';
import { mensajeDelBackend } from '@/lib/apiError';
import { descargarRecetaPdf } from '@/lib/pdf/expedientePdf';
import type { Cita } from '@/features/citas/citas.types';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import {
  useActualizarNota,
  useCerrarNota,
  useCrearNota,
  useNotasDeLaCita,
} from './expediente.queries';
import { esBorrador, esNotaDeOtroMedico } from './expediente.types';
import type { NotaConsulta } from './expediente.types';
import {
  useCrearPrescripcion,
  usePrescripcionesDeLaNota,
  useReactivarPrescripcion,
  useSuspenderPrescripcion,
} from './prescripcion.queries';
import type { PrescripcionRequest } from './prescripcion.types';
import { SignosVitalesForm } from './SignosVitalesForm';
import {
  SIGNOS_VITALES_VACIOS,
  signosVitalesAPayload,
  signosVitalesDesdeNota,
  type SignosVitales,
} from './signosVitales';
import { DiagnosticoForm, type DiagnosticoFormValor } from './DiagnosticoForm';
import { TablaDePrescripciones } from './TablaDePrescripciones';
import { PrescripcionFormModal } from './PrescripcionFormModal';
import { HistoriaClinicaPanel } from './HistoriaClinicaPanel';

const TEXTAREA_CLASS =
  'block w-full rounded-lg border border-[#CBD5E1] bg-white p-3 text-sm text-[#0B1C30] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#088395] focus:ring-3 focus:ring-[#06B6D4]/15';

const MENSAJE_SIN_CITA_ATENDIDA =
  'No hay una cita atendida de este paciente para documentar. Marca la atención en la agenda y vuelve a esta pantalla.';
const MENSAJE_ERROR_CITAS =
  'No fue posible consultar las citas atendidas de este paciente: sin ellas no se puede escribir la nota.';
const MENSAJE_ERROR_GUARDADO =
  'No fue posible guardar la nota. Revisa la conexión con el servicio e inténtalo de nuevo.';
const MENSAJE_ERROR_PRESCRIPCION =
  'No fue posible completar la acción sobre la receta. Revisa la conexión con el servicio e inténtalo de nuevo.';

const fechaDeLaCita = (iso: string) => new Date(iso).toLocaleString('es-MX');

function valoresIniciales(notaOriginal: NotaConsulta | null) {
  if (notaOriginal && esBorrador(notaOriginal)) {
    return {
      contenido: notaOriginal.contenido,
      vitales: signosVitalesDesdeNota(notaOriginal),
      diagnostico: {
        diagnosticoCie10: notaOriginal.diagnosticoCie10,
        diagnosticoCie10Descripcion: notaOriginal.diagnosticoCie10Descripcion,
        diagnosticoTexto: notaOriginal.diagnosticoTexto ?? '',
      },
      tratamiento: notaOriginal.tratamiento ?? '',
    };
  }
  return {
    contenido: '',
    vitales: SIGNOS_VITALES_VACIOS,
    diagnostico: { diagnosticoCie10: null, diagnosticoCie10Descripcion: null, diagnosticoTexto: '' },
    tratamiento: '',
  };
}

interface ConsultaFormularioProps {
  notaOriginal: NotaConsulta | null;
  citaActivaId: string;
  puedeRegistrar: boolean;
  medicoDeLaSesion: string | null;
  paciente: Paciente;
  organizacion: Organizacion | null;
  medicoDeSesion: Medico | undefined;
}

/**
 * El formulario de la nota, montado con una `key` de la cita y de la nota en la pantalla que lo
 * contiene (`ConsultaTab`): cambiar de cita o pasar de alta a edición lo remonta con los valores
 * iniciales correctos, sin un efecto que sincronice el estado a mano.
 */
function ConsultaFormulario({
  notaOriginal,
  citaActivaId,
  puedeRegistrar,
  medicoDeLaSesion,
  paciente,
  organizacion,
  medicoDeSesion,
}: ConsultaFormularioProps) {
  const puedeEscribir =
    puedeRegistrar &&
    !(notaOriginal !== null && esNotaDeOtroMedico(notaOriginal, medicoDeLaSesion));
  const [valores] = useState(() => valoresIniciales(notaOriginal));
  const [contenido, setContenido] = useState(valores.contenido);
  const [vitales, setVitales] = useState<SignosVitales>(valores.vitales);
  const [diagnostico, setDiagnostico] = useState<DiagnosticoFormValor>(valores.diagnostico);
  const [tratamiento, setTratamiento] = useState(valores.tratamiento);
  const [errorDeAccion, setErrorDeAccion] = useState<string | null>(null);
  const [aviso, setAviso] = useState<string | null>(null);

  const notaId = notaOriginal && esBorrador(notaOriginal) ? notaOriginal.id : null;

  const crear = useCrearNota(citaActivaId);
  const actualizar = useActualizarNota();
  const cerrar = useCerrarNota();

  const prescripciones = usePrescripcionesDeLaNota(notaId);
  const medicamentosActivos = (prescripciones.data ?? []).filter((p) => p.activo);
  const crearPrescripcion = useCrearPrescripcion(notaId);
  const suspenderPrescripcion = useSuspenderPrescripcion(notaId);
  const reactivarPrescripcion = useReactivarPrescripcion(notaId);
  const [agregandoMedicamento, setAgregandoMedicamento] = useState(false);
  const [errorDeReceta, setErrorDeReceta] = useState<string | null>(null);

  const puedeGuardar =
    contenido.trim() !== '' && diagnostico.diagnosticoTexto.trim() !== '' && tratamiento.trim() !== '';

  const payload = () => ({
    contenido,
    ...signosVitalesAPayload(vitales),
    diagnosticoCie10: diagnostico.diagnosticoCie10,
    diagnosticoTexto: diagnostico.diagnosticoTexto,
    tratamiento,
  });

  const guardarBorrador = async () => {
    if (!puedeGuardar) return;
    setErrorDeAccion(null);
    try {
      if (notaId) {
        await actualizar.mutateAsync({ id: notaId, payload: payload() });
      } else {
        await crear.mutateAsync(payload());
      }
      setAviso('Nota guardada correctamente.');
    } catch (err) {
      setErrorDeAccion(mensajeDelBackend(err, MENSAJE_ERROR_GUARDADO));
    }
  };

  const guardarYCerrar = async () => {
    if (!puedeGuardar) return;
    setErrorDeAccion(null);
    try {
      const guardada = notaId
        ? await actualizar.mutateAsync({ id: notaId, payload: payload() })
        : await crear.mutateAsync(payload());
      await cerrar.mutateAsync(guardada.id);
      setAviso('Consulta cerrada correctamente.');
    } catch (err) {
      setErrorDeAccion(mensajeDelBackend(err, MENSAJE_ERROR_GUARDADO));
    }
  };

  const agregarMedicamento = async (datos: PrescripcionRequest) => {
    setErrorDeReceta(null);
    try {
      await crearPrescripcion.mutateAsync(datos);
      setAgregandoMedicamento(false);
    } catch (err) {
      setErrorDeReceta(mensajeDelBackend(err, MENSAJE_ERROR_PRESCRIPCION));
    }
  };

  const suspenderMedicamento = async (id: string) => {
    setErrorDeReceta(null);
    try {
      await suspenderPrescripcion.mutateAsync(id);
    } catch (err) {
      setErrorDeReceta(mensajeDelBackend(err, MENSAJE_ERROR_PRESCRIPCION));
    }
  };

  const reactivarMedicamento = async (id: string) => {
    setErrorDeReceta(null);
    try {
      await reactivarPrescripcion.mutateAsync(id);
    } catch (err) {
      setErrorDeReceta(mensajeDelBackend(err, MENSAJE_ERROR_PRESCRIPCION));
    }
  };

  return (
    <>
      {aviso && (
        <Alert variant="success" title="Notificación">
          {aviso}
        </Alert>
      )}

      <Card>
        <CardContent className="p-4 space-y-4">
          <h3 className="text-sm font-bold text-[#0B1C30]">Signos vitales</h3>
          <SignosVitalesForm valor={vitales} onCambiar={setVitales} />

          <div>
            <label
              htmlFor="padecimiento-actual"
              className="block text-xs font-semibold text-[#0B1C30] uppercase tracking-wider mb-1.5"
            >
              Padecimiento actual <span className="text-[#E11D48]">*</span>
            </label>
            <textarea
              id="padecimiento-actual"
              rows={5}
              className={TEXTAREA_CLASS}
              placeholder="Motivo, hallazgos, evolución..."
              value={contenido}
              disabled={!puedeEscribir}
              onChange={(e) => setContenido(e.target.value)}
            />
          </div>

          <h3 className="text-sm font-bold text-[#0B1C30]">Diagnóstico</h3>
          <DiagnosticoForm valor={diagnostico} onCambiar={setDiagnostico} />

          <div className="flex items-center justify-between">
            <h3 className="text-sm font-bold text-[#0B1C30]">Receta médica</h3>
            <div className="flex items-center gap-2">
              {notaId && (
                <Button
                  variant="outline"
                  size="sm"
                  disabled={!organizacion || medicamentosActivos.length === 0}
                  onClick={() => {
                    if (!organizacion) return;
                    descargarRecetaPdf({
                      organizacion,
                      medico: medicoDeSesion,
                      paciente,
                      prescripciones: medicamentosActivos,
                      signosVitales: vitales,
                      diagnosticoTexto: diagnostico.diagnosticoTexto || null,
                    });
                  }}
                  leftIcon={<Download className="w-3.5 h-3.5" />}
                >
                  Descargar receta
                </Button>
              )}
              {puedeEscribir && notaId && (
                <Button
                  variant="outline"
                  size="sm"
                  onClick={() => setAgregandoMedicamento(true)}
                  leftIcon={<Plus className="w-3.5 h-3.5" />}
                >
                  Agregar medicamento
                </Button>
              )}
            </div>
          </div>

          {!notaId ? (
            <p className="text-xs text-[#94A3B8]">
              Guarda la nota en borrador para poder agregar medicamentos a la receta.
            </p>
          ) : (
            <>
              {errorDeReceta && (
                <Alert variant="error" title="No se pudo completar la acción">
                  {errorDeReceta}
                </Alert>
              )}
              <TablaDePrescripciones
                prescripciones={prescripciones.data ?? []}
                cargando={prescripciones.isLoading}
                puedeRegistrar={puedeEscribir}
                cambiandoEstadoId={
                  suspenderPrescripcion.isPending
                    ? (suspenderPrescripcion.variables ?? null)
                    : reactivarPrescripcion.isPending
                      ? (reactivarPrescripcion.variables ?? null)
                      : null
                }
                onSuspender={(p) => suspenderMedicamento(p.id)}
                onReactivar={(p) => reactivarMedicamento(p.id)}
              />
            </>
          )}

          <div>
            <label
              htmlFor="tratamiento-de-la-consulta"
              className="block text-xs font-semibold text-[#0B1C30] uppercase tracking-wider mb-1.5"
            >
              Tratamiento <span className="text-[#E11D48]">*</span>
            </label>
            <textarea
              id="tratamiento-de-la-consulta"
              rows={3}
              className={TEXTAREA_CLASS}
              placeholder="Indicaciones generales, al menos el medicamento con dosis, vía y periodicidad cuando aplique..."
              value={tratamiento}
              disabled={!puedeEscribir}
              onChange={(e) => setTratamiento(e.target.value)}
            />
          </div>

          {errorDeAccion && (
            <Alert variant="error" title="No se pudo guardar la nota">
              {errorDeAccion}
            </Alert>
          )}

          {puedeEscribir && (
            <div className="flex justify-end gap-2 pt-2 border-t border-[#F1F5F9]">
              <Button
                variant="outline"
                isLoading={crear.isPending || actualizar.isPending}
                disabled={!puedeGuardar}
                onClick={guardarBorrador}
                leftIcon={<Save className="w-3.5 h-3.5" />}
              >
                Guardar borrador
              </Button>
              <Button
                variant="primary"
                isLoading={cerrar.isPending}
                disabled={!puedeGuardar}
                onClick={guardarYCerrar}
                leftIcon={<Lock className="w-3.5 h-3.5 text-[#88BDDC]" />}
              >
                Guardar y cerrar consulta
              </Button>
            </div>
          )}
        </CardContent>
      </Card>

      {agregandoMedicamento && (
        <PrescripcionFormModal
          pacienteNombre={paciente.nombre}
          enviando={crearPrescripcion.isPending}
          error={errorDeReceta}
          onCancelar={() => {
            setAgregandoMedicamento(false);
            setErrorDeReceta(null);
          }}
          onGuardar={agregarMedicamento}
        />
      )}
    </>
  );
}

interface RecetaDeNotaCerradaProps {
  nota: NotaConsulta;
  puedeRegistrar: boolean;
  medicoDeLaSesion: string | null;
  paciente: Paciente;
  organizacion: Organizacion | null;
  medicoDeSesion: Medico | undefined;
}

/**
 * Receta de una nota ya cerrada: la nota en sí no se reabre (se enmienda con "Corregir"), pero los
 * medicamentos que ya tiene siguen consultables y la receta sigue descargable —suspender o
 * reactivar tampoco exige el borrador, solo el alta de uno nuevo lo exige (409 del backend)—, así
 * que esta vista no ofrece "Agregar medicamento".
 */
function RecetaDeNotaCerrada({
  nota,
  puedeRegistrar,
  medicoDeLaSesion,
  paciente,
  organizacion,
  medicoDeSesion,
}: RecetaDeNotaCerradaProps) {
  const puedeEscribir = puedeRegistrar && !esNotaDeOtroMedico(nota, medicoDeLaSesion);
  const [errorDeReceta, setErrorDeReceta] = useState<string | null>(null);
  const prescripciones = usePrescripcionesDeLaNota(nota.id);
  const medicamentosActivos = (prescripciones.data ?? []).filter((p) => p.activo);
  const suspenderPrescripcion = useSuspenderPrescripcion(nota.id);
  const reactivarPrescripcion = useReactivarPrescripcion(nota.id);

  const suspenderMedicamento = async (id: string) => {
    setErrorDeReceta(null);
    try {
      await suspenderPrescripcion.mutateAsync(id);
    } catch (err) {
      setErrorDeReceta(mensajeDelBackend(err, MENSAJE_ERROR_PRESCRIPCION));
    }
  };

  const reactivarMedicamento = async (id: string) => {
    setErrorDeReceta(null);
    try {
      await reactivarPrescripcion.mutateAsync(id);
    } catch (err) {
      setErrorDeReceta(mensajeDelBackend(err, MENSAJE_ERROR_PRESCRIPCION));
    }
  };

  return (
    <Card>
      <CardContent className="p-4 space-y-3">
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-bold text-[#0B1C30]">Receta médica</h3>
          <Button
            variant="outline"
            size="sm"
            disabled={!organizacion || medicamentosActivos.length === 0}
            onClick={() => {
              if (!organizacion) return;
              descargarRecetaPdf({
                organizacion,
                medico: medicoDeSesion,
                paciente,
                prescripciones: medicamentosActivos,
                signosVitales: signosVitalesDesdeNota(nota),
                diagnosticoTexto: nota.diagnosticoTexto,
              });
            }}
            leftIcon={<Download className="w-3.5 h-3.5" />}
          >
            Descargar receta
          </Button>
        </div>
        {errorDeReceta && (
          <Alert variant="error" title="No se pudo completar la acción">
            {errorDeReceta}
          </Alert>
        )}
        <TablaDePrescripciones
          prescripciones={prescripciones.data ?? []}
          cargando={prescripciones.isLoading}
          puedeRegistrar={puedeEscribir}
          cambiandoEstadoId={
            suspenderPrescripcion.isPending
              ? (suspenderPrescripcion.variables ?? null)
              : reactivarPrescripcion.isPending
                ? (reactivarPrescripcion.variables ?? null)
                : null
          }
          onSuspender={(p) => suspenderMedicamento(p.id)}
          onReactivar={(p) => reactivarMedicamento(p.id)}
        />
      </CardContent>
    </Card>
  );
}

export interface ConsultaTabProps {
  paciente: Paciente;
  puedeRegistrar: boolean;
  citasAtendidas: Cita[];
  errorDeCitas?: boolean;
  organizacion: Organizacion | null;
  medicoDeSesion: Medico | undefined;
  /** Médico de la sesión; null cuando no la hay, y entonces no se filtra por autoría. */
  medicoDeLaSesion: string | null;
}

/**
 * Pestaña de consulta: signos vitales, antecedentes, diagnóstico CIE-10 y receta estructurada de la
 * atención de hoy.
 *
 * Orquesta tres anclas del contrato real —`NotaConsulta`, `HistoriaClinica` y `Prescripcion`—, cada
 * una con su propio verbo de escritura; no hay un solo "guardar" que las junte en una transacción
 * porque el backend tampoco la ofrece. El formulario de la nota es en línea (sin `Modal`),
 * deliberado para igualar la captura de referencia: es el único flujo de edición del dominio sin
 * diálogo emergente.
 */
export function ConsultaTab({
  paciente,
  puedeRegistrar,
  citasAtendidas,
  errorDeCitas = false,
  organizacion,
  medicoDeSesion,
  medicoDeLaSesion,
}: ConsultaTabProps) {
  const [citaElegida, setCitaElegida] = useState<string | null>(null);
  const citaActivaId = citaElegida ?? citasAtendidas[0]?.id ?? null;

  const notasDeLaCita = useNotasDeLaCita(citaActivaId);
  const notaOriginal = (notasDeLaCita.data ?? []).find((n) => n.correccionDe === null) ?? null;

  if (errorDeCitas) {
    return (
      <Alert variant="warning" title="Sin citas atendidas disponibles">
        {MENSAJE_ERROR_CITAS}
      </Alert>
    );
  }

  if (citaActivaId === null) {
    return <p className="text-sm text-[#94A3B8] text-center py-12">{MENSAJE_SIN_CITA_ATENDIDA}</p>;
  }

  const notaCerrada = notaOriginal !== null && !esBorrador(notaOriginal);

  return (
    <div className="grid grid-cols-1 lg:grid-cols-3 gap-4">
      <div className="lg:col-span-2 space-y-4">
        {citasAtendidas.length > 1 && (
          <Select
            label="Cita atendida"
            value={citaActivaId}
            onChange={(e) => setCitaElegida(e.target.value)}
            options={citasAtendidas.map((cita) => ({
              value: cita.id,
              label: fechaDeLaCita(cita.fechaHora),
            }))}
          />
        )}

        {notaCerrada ? (
          <>
            <Alert variant="info" title="No hay consulta activa">
              La nota de esta cita ya está cerrada: es registro clínico firmado. Para enmendarla,
              usa "Corregir" desde la pestaña Consultas Anteriores.
            </Alert>
            {notaOriginal && (
              <RecetaDeNotaCerrada
                nota={notaOriginal}
                puedeRegistrar={puedeRegistrar}
                medicoDeLaSesion={medicoDeLaSesion}
                paciente={paciente}
                organizacion={organizacion}
                medicoDeSesion={medicoDeSesion}
              />
            )}
          </>
        ) : (
          <ConsultaFormulario
            key={`${citaActivaId}:${notaOriginal?.id ?? 'nueva'}`}
            notaOriginal={notaOriginal}
            citaActivaId={citaActivaId}
            puedeRegistrar={puedeRegistrar}
            medicoDeLaSesion={medicoDeLaSesion}
            paciente={paciente}
            organizacion={organizacion}
            medicoDeSesion={medicoDeSesion}
          />
        )}
      </div>

      <div>
        <HistoriaClinicaPanel pacienteId={paciente.id} puedeRegistrar={puedeRegistrar} />
      </div>
    </div>
  );
}
