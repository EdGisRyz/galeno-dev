package com.intoglobe.clinicas.integracion.audit;

/**
 * Puerto de registro de auditoría: recibe un {@link EventoDeAuditoria} y no devuelve nada.
 *
 * <p><strong>Por qué un puerto y no una llamada directa.</strong> El destino cambia —hoy el log, mañana
 * el servicio de auditoría de InToGlobe— y el puerto nombra la responsabilidad, no la tecnología, así
 * que ni los servicios que auditan ni sus pruebas cambian: cambia la implementación que publica
 * {@link ConfiguracionDeAuditoria}.</p>
 *
 * <p><strong>Quien implementa no puede bloquear.</strong> La auditoría es <em>fire-and-forget</em>
 * (ADR-014): un fallo del registro no impide que la operación clínica responda. Por eso
 * {@link #registrar(EventoDeAuditoria)} no declara excepciones comprobadas y quien la llama desde un
 * servicio envuelve la llamada; una implementación remota debe además ser rápida y acotada —del orden
 * de dos segundos— para que auditar no se convierta en la latencia de la consulta.</p>
 */
public interface RegistroDeAuditoria {

    /**
     * Registra un evento de auditoría.
     *
     * <p>Se llama <em>después</em> de que la operación auditada tuvo éxito, nunca antes ni en el camino
     * de un rechazo: un evento significa «este acceso se concedió».</p>
     *
     * @param evento evento completo; sus campos no admiten nulos
     */
    void registrar(EventoDeAuditoria evento);
}
