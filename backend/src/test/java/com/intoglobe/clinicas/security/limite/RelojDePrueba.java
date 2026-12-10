package com.intoglobe.clinicas.security.limite;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Reloj que las pruebas mueven a mano, sin esperar.
 *
 * <p>El limitador del registro recibe su reloj como dependencia justamente para esto: una ventana de
 * un minuto o una cuota diaria no se pueden probar con {@code Thread.sleep} sin volver la suite
 * lenta y frágil. Aquí el tiempo avanza cuando la prueba lo dice.</p>
 *
 * <p>{@link #withZone(ZoneId)} devuelve este mismo reloj: es un doble de pruebas y ninguna prueba
 * necesita dos husos distintos. La zona es UTC para que los instantes del archivo y los que calcula
 * el limitador coincidan sin conversión.</p>
 */
final class RelojDePrueba extends Clock {

    /** Instante de partida: uno cualquiera, fijo, para que las pruebas sean reproducibles. */
    static final Instant INICIO = Instant.parse("2026-12-11T09:00:00Z");

    private volatile Instant ahora;

    RelojDePrueba() {
        this(INICIO);
    }

    RelojDePrueba(Instant ahora) {
        this.ahora = ahora;
    }

    /**
     * Avanza el reloj la duración indicada.
     *
     * @param duracion cuánto tiempo pasa
     */
    void avanzar(Duration duracion) {
        ahora = ahora.plus(duracion);
    }

    /**
     * Devuelve el instante actual del reloj de pruebas.
     *
     * @return el instante que las pruebas fijaron
     */
    Instant ahora() {
        return ahora;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zona) {
        return this;
    }

    @Override
    public Instant instant() {
        return ahora;
    }
}
