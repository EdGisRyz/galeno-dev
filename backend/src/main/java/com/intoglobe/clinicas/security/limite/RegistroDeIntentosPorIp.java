package com.intoglobe.clinicas.security.limite;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Estado en memoria del límite del registro público: intentos por IP y cuota global de altas
 * (ADR-018).
 *
 * <p><strong>Tres dimensiones, porque frenan ataques distintos:</strong> la ventana corta frena el pico,
 * la cuota diaria por IP frena la suma de una IP y la cuota global pone el techo del servicio sin
 * importar cuántas IP participen. Solo la tercera no se esquiva repartiendo intentos, y mientras no
 * exista verificación de correo es el único tope honesto de clínicas nuevas por día.</p>
 *
 * <p><strong>Ventana deslizante y no cubeta fija:</strong> cada clave guarda los instantes de sus
 * intentos admitidos, así que el borde del minuto no deja pasar diez en dos segundos ni el cambio de
 * fecha regala el doble de altas. Un rechazo del limitador <strong>no</strong> se anota; si se anotara,
 * cada reintento renovaría el castigo.</p>
 *
 * <p><strong>Memoria acotada:</strong> al llegar al techo de IP se descarta la entrada menos usada, y
 * una purga por minuto elimina las inactivas. La cuota global vive fuera de ese mapa justamente para
 * que el techo del servicio sobreviva a la presión de memoria. El reloj entra por constructor para
 * que las pruebas muevan la ventana sin dormir el hilo.</p>
 */
public final class RegistroDeIntentosPorIp {

    /** Ventana corta: el pico. */
    public static final Duration VENTANA_CORTA = Duration.ofMinutes(1);

    /** Ventana diaria: la suma del día, medida como 24 horas hacia atrás. */
    public static final Duration VENTANA_DIARIA = Duration.ofHours(24);

    private final int intentosPorMinuto;
    private final int intentosPorDia;
    private final int cuotaDeAltasPorDia;
    private final int maximoDeIps;
    private final Clock reloj;

    /**
     * Intentos por IP, en orden de acceso para poder descartar el menos usado al llegar al techo.
     */
    private final Map<String, Deque<Instant>> intentosPorIp = new LinkedHashMap<>(64, 0.75f, true);

    /** Altas admitidas del servicio, sin importar la IP. Nunca se descarta por presión de memoria. */
    private final Deque<Instant> altasDelServicio = new ArrayDeque<>();

    private Instant siguientePurga;

    /**
     * Crea el registro con sus tres dimensiones, su techo de memoria y su reloj.
     *
     * @param intentosPorMinuto altas admitidas por IP en la ventana corta
     * @param intentosPorDia    altas admitidas por IP en la ventana diaria
     * @param cuotaDeAltasPorDia altas admitidas en total por la instancia en la ventana diaria
     * @param maximoDeIps       máximo de IP rastreadas a la vez; al llegar, se descarta la menos usada
     * @param reloj             reloj del que se lee el instante de cada intento
     */
    public RegistroDeIntentosPorIp(int intentosPorMinuto, int intentosPorDia, int cuotaDeAltasPorDia,
            int maximoDeIps, Clock reloj) {
        if (intentosPorMinuto < 1 || intentosPorDia < 1 || cuotaDeAltasPorDia < 1 || maximoDeIps < 1) {
            throw new IllegalArgumentException(
                    "Los límites del registro deben ser al menos 1: " + intentosPorMinuto + " por minuto, "
                            + intentosPorDia + " por día y por IP, " + cuotaDeAltasPorDia
                            + " altas por día en total y " + maximoDeIps + " IP rastreadas");
        }
        this.intentosPorMinuto = intentosPorMinuto;
        this.intentosPorDia = intentosPorDia;
        this.cuotaDeAltasPorDia = cuotaDeAltasPorDia;
        this.maximoDeIps = maximoDeIps;
        this.reloj = Objects.requireNonNull(reloj, "el reloj del límite no puede ser nulo");
    }

    /**
     * Evalúa si una petición de registro puede continuar, y la anota si puede.
     *
     * @param ip IP de origen de la petición
     * @return la decisión, con el plazo de reintento cuando se rechaza
     */
    public synchronized DecisionDeLimite evaluar(String ip) {
        Instant ahora = reloj.instant();
        purgarEntradasInactivas(ahora);

        descartarVencidos(altasDelServicio, ahora);
        if (altasDelServicio.size() >= cuotaDeAltasPorDia) {
            return DecisionDeLimite.rechazada(MotivoDeRechazo.CUOTA_GLOBAL_DE_ALTAS,
                    segundosHasta(altasDelServicio.peekFirst().plus(VENTANA_DIARIA), ahora));
        }

        Deque<Instant> intentos = registroDeLaIp(clave(ip), ahora);

        Instant desdeLaVentanaCorta = ahora.minus(VENTANA_CORTA);
        Instant primeroDeLaVentanaCorta = null;
        int enLaVentanaCorta = 0;
        for (Instant intento : intentos) {
            if (!intento.isBefore(desdeLaVentanaCorta)) {
                if (primeroDeLaVentanaCorta == null) {
                    primeroDeLaVentanaCorta = intento;
                }
                enLaVentanaCorta++;
            }
        }

        if (enLaVentanaCorta >= intentosPorMinuto) {
            return DecisionDeLimite.rechazada(MotivoDeRechazo.VENTANA_CORTA,
                    segundosHasta(primeroDeLaVentanaCorta.plus(VENTANA_CORTA), ahora));
        }
        if (intentos.size() >= intentosPorDia) {
            return DecisionDeLimite.rechazada(MotivoDeRechazo.CUOTA_DIARIA,
                    segundosHasta(intentos.peekFirst().plus(VENTANA_DIARIA), ahora));
        }

        anotar(intentos, ahora);
        anotar(altasDelServicio, ahora);
        return DecisionDeLimite.permitida();
    }

    /**
     * Número de IP con intentos vivos. Existe para que una prueba pueda fijar que el mapa no crece
     * sin freno; no se usa en producción.
     *
     * @return cuántas IP están registradas ahora mismo
     */
    synchronized int ipsRegistradas() {
        return intentosPorIp.size();
    }

    /**
     * Devuelve el registro de intentos de una IP, creándolo si hace falta y haciendo sitio si el mapa
     * está en su techo.
     *
     * @param ip    IP normalizada
     * @param ahora instante actual, para descartar lo vencido
     * @return la cola de intentos de esa IP, en orden ascendente
     */
    private Deque<Instant> registroDeLaIp(String ip, Instant ahora) {
        Deque<Instant> intentos = intentosPorIp.get(ip);
        if (intentos == null) {
            if (intentosPorIp.size() >= maximoDeIps) {
                // Descarta la entrada menos usada: con orden de acceso, es la primera del mapa.
                Iterator<String> menosUsada = intentosPorIp.keySet().iterator();
                menosUsada.next();
                menosUsada.remove();
            }
            intentos = new ArrayDeque<>();
            intentosPorIp.put(ip, intentos);
        }
        descartarVencidos(intentos, ahora);
        return intentos;
    }

    private void purgarEntradasInactivas(Instant ahora) {
        if (siguientePurga != null && ahora.isBefore(siguientePurga)) {
            return;
        }
        Iterator<Deque<Instant>> entradas = intentosPorIp.values().iterator();
        while (entradas.hasNext()) {
            Deque<Instant> intentos = entradas.next();
            descartarVencidos(intentos, ahora);
            if (intentos.isEmpty()) {
                entradas.remove();
            }
        }
        siguientePurga = ahora.plus(VENTANA_CORTA);
    }

    private static void anotar(Deque<Instant> intentos, Instant ahora) {
        // El reloj del sistema puede retroceder unos milisegundos (ajuste de hora): se mantiene el
        // orden ascendente del que dependen las cuentas y la purga.
        while (!intentos.isEmpty() && intentos.peekLast().isAfter(ahora)) {
            intentos.pollLast();
        }
        intentos.addLast(ahora);
    }

    private static void descartarVencidos(Deque<Instant> intentos, Instant ahora) {
        Instant corte = ahora.minus(VENTANA_DIARIA);
        while (!intentos.isEmpty() && intentos.peekFirst().isBefore(corte)) {
            intentos.pollFirst();
        }
    }

    private static String clave(String ip) {
        return ip == null || ip.isBlank() ? DireccionDeOrigen.DESCONOCIDA : ip.trim();
    }

    private static long segundosHasta(Instant fin, Instant ahora) {
        long milisegundos = Duration.between(ahora, fin).toMillis();
        if (milisegundos <= 0) {
            return 1L;
        }
        return (milisegundos + 999L) / 1000L;
    }
}
