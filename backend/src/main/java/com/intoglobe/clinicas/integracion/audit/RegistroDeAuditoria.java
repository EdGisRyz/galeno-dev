package com.intoglobe.clinicas.integracion.audit;

/**
 * Puerto de registro de auditoría: recibe un {@link EventoDeAuditoria} y no devuelve nada.
 *
 * <p><strong>Por qué un puerto y no una llamada directa.</strong> El destino del evento cambia:
 * hoy el log del backend —lo único que se puede usar mientras la plataforma no publique su
 * contrato HTTP— y mañana el servicio de auditoría de InToGlobe. El puerto nombra la
 * responsabilidad —registrar un evento— y no la tecnología, así que ni los servicios que auditan
 * ni sus pruebas cambian cuando llegue el adaptador de plataforma: cambia la implementación que
 * publica {@link ConfiguracionDeAuditoria}.</p>
 *
 * <p><strong>Contrato de quien implementa: no puede bloquear.</strong> La auditoría es
 * <em>fire-and-forget</em> (S5): un fallo del registro no impide que la operación clínica
 * responda. Por eso {@link #registrar(EventoDeAuditoria)} no declara excepciones comprobadas y
 * quien la llama desde un servicio envuelve la llamada: si aun así lanza una excepción de
 * ejecución, la operación ya hecha responde igual y queda un aviso en el log. Una implementación
 * remota debe además ser rápida y acotada —el contrato conocido del servicio de auditoría usa un
 * tiempo de espera de unos dos segundos— para que el coste de auditar no se convierta en la
 * latencia de la consulta.</p>
 */
public interface RegistroDeAuditoria {

    /**
     * Registra un evento de auditoría.
     *
     * <p>Se llama <em>después</em> de que la operación auditada tuvo éxito, nunca antes ni en el
     * camino de un rechazo: un evento significa «este acceso se concedió».</p>
     *
     * @param evento evento completo; sus campos no admiten nulos
     */
    void registrar(EventoDeAuditoria evento);
}
