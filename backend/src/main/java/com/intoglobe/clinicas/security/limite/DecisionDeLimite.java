package com.intoglobe.clinicas.security.limite;

/**
 * Resultado de evaluar el límite para una IP: pasa, o no pasa y con qué plazo reintentar (ADR-018).
 *
 * <p>La decisión lleva los segundos del reintento porque sin {@code Retry-After} un cliente honesto
 * reintenta a ciegas y uno automatizado reintenta en bucle. Los segundos se cuentan desde el intento
 * admitido más antiguo que todavía vale, que es cuando la ventana vuelve a tener hueco.</p>
 *
 * @param permitido              {@code true} si la petición puede continuar
 * @param motivo                 dimensión que rechazó ({@code null} si se permitió)
 * @param segundosParaReintentar segundos que faltan para que la ventana tenga hueco (0 si se permitió)
 */
public record DecisionDeLimite(boolean permitido, MotivoDeRechazo motivo, long segundosParaReintentar) {

    /**
     * Decide que la petición puede continuar.
     *
     * @return decisión permitida, sin motivo ni plazo
     */
    public static DecisionDeLimite permitida() {
        return new DecisionDeLimite(true, null, 0L);
    }

    /**
     * Decide que la petición se rechaza.
     *
     * @param motivo                 dimensión que se agotó
     * @param segundosParaReintentar segundos hasta que vuelva a haber hueco, siempre al menos uno
     * @return decisión de rechazo
     */
    public static DecisionDeLimite rechazada(MotivoDeRechazo motivo, long segundosParaReintentar) {
        return new DecisionDeLimite(false, motivo, Math.max(1L, segundosParaReintentar));
    }
}
