import { useState } from 'react';
import { Alert, Badge, Button, Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui';
import { Plus, RefreshCw } from 'lucide-react';
import { mensajeDelBackend } from '@/lib/apiError';
import { AvisoDeDemostracion } from './AvisoDeDemostracion';
import { useCrearDiagnosticoDemo, useDiagnosticosDemo } from './expedienteDemo.queries';
import type { DiagnosticoDemoPayload } from './expedienteDemo.service';
import { DiagnosticoFormModal } from './DiagnosticoFormModal';

const MENSAJE_ERROR_DEMO =
  'No fue posible obtener los diagnósticos de demostración. Revisa la conexión con el servicio e inténtalo de nuevo.';

export interface DiagnosticosPanelProps {
  pacienteId: string;
  pacienteNombre: string;
  puedeRegistrar: boolean;
}

/**
 * Pestaña de diagnósticos — **demostración**.
 *
 * Sin backend: se sirve del mock de desarrollo y lo declara. Tiene su propia consulta, su propia
 * carga y su propio error, de modo que su fallo no vacía la nota de consulta (que sí es real) ni
 * arrastra a las prescripciones.
 */
export function DiagnosticosPanel({
  pacienteId,
  pacienteNombre,
  puedeRegistrar,
}: DiagnosticosPanelProps) {
  const diagnosticos = useDiagnosticosDemo(pacienteId);
  const crear = useCrearDiagnosticoDemo(pacienteId);

  const [creando, setCreando] = useState(false);
  const [errorDeGuardado, setErrorDeGuardado] = useState<string | null>(null);
  const [aviso, setAviso] = useState<string | null>(null);

  const guardar = async (payload: DiagnosticoDemoPayload) => {
    setErrorDeGuardado(null);
    try {
      await crear.mutateAsync(payload);
      setCreando(false);
      setAviso('Diagnóstico registrado correctamente.');
    } catch (err) {
      setErrorDeGuardado(mensajeDelBackend(err, MENSAJE_ERROR_DEMO));
    }
  };

  return (
    <div className="space-y-3">
      <AvisoDeDemostracion>
        Los diagnósticos son datos de prueba: el backend todavía no expone su catálogo ni su
        registro. La pestaña de notas de consulta sí trabaja con el expediente real.
      </AvisoDeDemostracion>

      {aviso && (
        <Alert variant="success" title="Notificación">
          {aviso}
        </Alert>
      )}

      {puedeRegistrar && (
        <div className="flex justify-end">
          <Button
            variant="primary"
            size="sm"
            onClick={() => {
              setErrorDeGuardado(null);
              setCreando(true);
            }}
            leftIcon={<Plus className="w-4 h-4 text-[#88BDDC]" />}
          >
            Nuevo diagnóstico
          </Button>
        </div>
      )}

      {diagnosticos.isError ? (
        <Alert variant="error" title="No se pudieron cargar los diagnósticos">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
            <span>{mensajeDelBackend(diagnosticos.error, MENSAJE_ERROR_DEMO)}</span>
            <Button
              variant="outline"
              size="sm"
              onClick={() => diagnosticos.refetch()}
              leftIcon={<RefreshCw className="w-3.5 h-3.5" />}
            >
              Reintentar
            </Button>
          </div>
        </Alert>
      ) : (
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>CIE-10</TableHead>
              <TableHead>Descripción</TableHead>
              <TableHead>Tipo</TableHead>
              <TableHead>Estado</TableHead>
              <TableHead>Fecha</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {diagnosticos.isLoading ? (
              <TableRow>
                <TableCell colSpan={5} className="text-center py-8 text-[#94A3B8]">
                  Cargando diagnósticos...
                </TableCell>
              </TableRow>
            ) : (diagnosticos.data ?? []).length > 0 ? (
              (diagnosticos.data ?? []).map((diagnostico) => (
                <TableRow key={diagnostico.id}>
                  <TableCell>
                    <span className="text-xs font-mono text-[#0A4D68]">
                      {diagnostico.codigo_cie10}
                    </span>
                  </TableCell>
                  <TableCell>
                    <span className="text-xs text-[#41484D]">{diagnostico.descripcion}</span>
                  </TableCell>
                  <TableCell>
                    <Badge variant="default">{diagnostico.tipo}</Badge>
                  </TableCell>
                  <TableCell>
                    <Badge
                      variant={diagnostico.estado === 'ACTIVO' ? 'success' : 'default'}
                      showDot
                    >
                      {diagnostico.estado}
                    </Badge>
                  </TableCell>
                  <TableCell>
                    <span className="text-xs text-[#64748B]">
                      {diagnostico.fecha_diagnostico || '—'}
                    </span>
                  </TableCell>
                </TableRow>
              ))
            ) : (
              <TableRow>
                <TableCell colSpan={5} className="text-center py-8 text-[#94A3B8]">
                  Este paciente todavía no tiene diagnósticos registrados.
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      )}

      {creando && (
        <DiagnosticoFormModal
          pacienteId={pacienteId}
          pacienteNombre={pacienteNombre}
          enviando={crear.isPending}
          error={errorDeGuardado}
          onCancelar={() => {
            setCreando(false);
            setErrorDeGuardado(null);
          }}
          onGuardar={guardar}
        />
      )}
    </div>
  );
}
