import { Button, Card, CardContent, Select } from '@/components/ui';
import { Filter } from 'lucide-react';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';

export interface AgendaFiltrosProps {
  patients: Paciente[];
  doctors: Medico[];
  /** Un médico ya solo ve su propia agenda: elegir "médico responsable" no tendría nada entre qué
   *  filtrar. */
  mostrarFiltroDeMedico: boolean;
  searchPatient: string;
  onSearchPatientChange: (valor: string) => void;
  selectedDoctorId: string;
  onSelectedDoctorIdChange: (valor: string) => void;
  selectedStatus: string;
  onSelectedStatusChange: (valor: string) => void;
  onLimpiar: () => void;
}

/** Barra de filtros de la agenda: paciente, médico responsable (si aplica) y estado de la cita. */
export function AgendaFiltros({
  patients,
  doctors,
  mostrarFiltroDeMedico,
  searchPatient,
  onSearchPatientChange,
  selectedDoctorId,
  onSelectedDoctorIdChange,
  selectedStatus,
  onSelectedStatusChange,
  onLimpiar,
}: AgendaFiltrosProps) {
  return (
    <Card>
      <CardContent className="p-4">
        <div className="grid grid-cols-1 sm:grid-cols-3 lg:grid-cols-4 gap-3 items-end">
          <Select
            label="Buscar Paciente"
            value={searchPatient}
            onChange={(e) => onSearchPatientChange(e.target.value)}
            options={[
              { value: 'all', label: 'Todos los Pacientes' },
              ...patients.map((p) => ({ value: p.id, label: p.nombre })),
            ]}
          />

          {mostrarFiltroDeMedico && (
            <Select
              label="Médico Responsable"
              value={selectedDoctorId}
              onChange={(e) => onSelectedDoctorIdChange(e.target.value)}
              options={[
                { value: 'all', label: 'Todos los Médicos' },
                ...doctors.map((d) => ({
                  value: d.id,
                  label: `${d.nombre} (${d.especialidad || 'Gral.'})`,
                })),
              ]}
            />
          )}

          <Select
            label="Estado de Cita"
            value={selectedStatus}
            onChange={(e) => onSelectedStatusChange(e.target.value)}
            options={[
              { value: 'all', label: 'Todos los Estados' },
              { value: 'CONFIRMADA', label: 'Confirmadas' },
              { value: 'SIN_CONFIRMAR', label: 'Sin Confirmar' },
              { value: 'ATENDIDA', label: 'Atendidas' },
              { value: 'CANCELADA', label: 'Canceladas' },
              { value: 'REAGENDADA', label: 'Reagendadas' },
              { value: 'NO_ASISTIO', label: 'No Asistió' },
            ]}
          />

          <Button variant="outline" className="w-full" onClick={onLimpiar} leftIcon={<Filter className="w-3.5 h-3.5" />}>
            Limpiar Filtros
          </Button>
        </div>
      </CardContent>
    </Card>
  );
}
