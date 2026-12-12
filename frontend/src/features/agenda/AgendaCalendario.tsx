import { useRef, useState } from 'react';
import FullCalendar from '@fullcalendar/react';
import dayGridPlugin from '@fullcalendar/daygrid';
import timeGridPlugin from '@fullcalendar/timegrid';
import interactionPlugin, { type DateClickArg } from '@fullcalendar/interaction';
import type { EventClickArg, EventInput, DateSelectArg, DatesSetArg } from '@fullcalendar/core';
import esLocale from '@fullcalendar/core/locales/es';
import { Button } from '@/components/ui';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import './agendaCalendario.css';

export type VistaCalendario = 'dayGridMonth' | 'timeGridWeek' | 'timeGridDay';

const VISTAS: { valor: VistaCalendario; etiqueta: string }[] = [
  { valor: 'dayGridMonth', etiqueta: 'Mes' },
  { valor: 'timeGridWeek', etiqueta: 'Semana' },
  { valor: 'timeGridDay', etiqueta: 'Día' },
];

export interface AgendaCalendarioProps {
  eventos: EventInput[];
  /** El usuario marcó un hueco vacío (clic en un día o selección de un rango de horas). */
  onSeleccionarRango: (inicioIso: string, finIso: string) => void;
  /** El usuario hizo clic sobre una cita ya existente. */
  onClicEvento: (citaId: string) => void;
  /** El rango visible cambió (navegación, cambio de vista o primer render), en ISO. La agenda del
   *  backend se pide por rango y exige los dos extremos, así que la pantalla sigue al calendario. */
  onCambioDeRango: (desdeIso: string, hastaIso: string) => void;
  /** Sin permiso para agendar ni para registrar ausencias: ni selecciona huecos ni da clic en un
   *  día vacío (`MEDICO` en la Agenda). */
  soloLectura?: boolean;
}

/**
 * Calendario de la agenda (FullCalendar), con una barra propia (flechas, título y Mes/Semana/Día)
 * en vez de la barra que trae la librería por defecto, para conservar los botones y colores del
 * resto de la aplicación.
 */
export function AgendaCalendario({
  eventos,
  onSeleccionarRango,
  onClicEvento,
  onCambioDeRango,
  soloLectura = false,
}: AgendaCalendarioProps) {
  const calendarRef = useRef<FullCalendar>(null);
  const [vista, setVista] = useState<VistaCalendario>('timeGridDay');
  const [titulo, setTitulo] = useState('');

  const cambiarVista = (valor: VistaCalendario) => {
    setVista(valor);
    calendarRef.current?.getApi().changeView(valor);
  };

  const moverRango = (direccion: -1 | 1) => {
    const api = calendarRef.current?.getApi();
    if (!api) return;
    if (direccion === 1) {
      api.next();
    } else {
      api.prev();
    }
  };

  const handleDatesSet = (arg: DatesSetArg) => {
    setTitulo(arg.view.title);
    // FullCalendar entrega los extremos de la vista completa (la semana entera en vista de mes),
    // que es exactamente el tramo que la agenda debe pedir.
    onCambioDeRango(arg.start.toISOString(), arg.end.toISOString());
  };

  // Mes: un clic en el día no trae hora, así que se ofrece una por defecto razonable.
  const handleDateClick = (arg: DateClickArg) => {
    const inicio = new Date(arg.date);
    if (arg.allDay) inicio.setHours(9, 0, 0, 0);
    const fin = new Date(inicio.getTime() + 30 * 60 * 1000);
    onSeleccionarRango(inicio.toISOString(), fin.toISOString());
  };

  // Semana/Día: arrastrar sobre la cuadrícula de horas sí trae el rango exacto.
  const handleSelect = (arg: DateSelectArg) => {
    onSeleccionarRango(arg.start.toISOString(), arg.end.toISOString());
    calendarRef.current?.getApi().unselect();
  };

  const handleEventClick = (arg: EventClickArg) => onClicEvento(arg.event.id);

  return (
    <div className="agenda-calendario space-y-3">
      <div className="flex items-center justify-between gap-3">
        <div className="flex items-center gap-1">
          <button
            type="button"
            onClick={() => moverRango(-1)}
            className="p-2 rounded-lg border border-[#CBD5E1] bg-white text-[#41484D] hover:bg-[#F8FAFC] transition-colors cursor-pointer"
            aria-label="Periodo anterior"
          >
            <ChevronLeft className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => moverRango(1)}
            className="p-2 rounded-lg border border-[#CBD5E1] bg-white text-[#41484D] hover:bg-[#F8FAFC] transition-colors cursor-pointer"
            aria-label="Periodo siguiente"
          >
            <ChevronRight className="w-4 h-4" />
          </button>
        </div>

        <h2 className="text-sm font-semibold text-[#0B1C30] capitalize text-center flex-1">
          {titulo}
        </h2>

        <div className="flex items-center gap-1.5">
          {VISTAS.map((v) => (
            <Button
              key={v.valor}
              variant={vista === v.valor ? 'primary' : 'outline'}
              size="sm"
              onClick={() => cambiarVista(v.valor)}
            >
              {v.etiqueta}
            </Button>
          ))}
        </div>
      </div>

      <FullCalendar
        ref={calendarRef}
        plugins={[dayGridPlugin, timeGridPlugin, interactionPlugin]}
        initialView={vista}
        headerToolbar={false}
        locale={esLocale}
        firstDay={1}
        height="auto"
        selectable={!soloLectura}
        selectMirror
        select={soloLectura ? undefined : handleSelect}
        dateClick={soloLectura ? undefined : handleDateClick}
        eventClick={handleEventClick}
        datesSet={handleDatesSet}
        events={eventos}
        slotMinTime="06:00:00"
        slotMaxTime="21:00:00"
        nowIndicator
      />
    </div>
  );
}
