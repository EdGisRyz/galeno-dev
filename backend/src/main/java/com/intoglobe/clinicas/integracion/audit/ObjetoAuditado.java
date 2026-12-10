package com.intoglobe.clinicas.integracion.audit;

import java.util.Objects;
import java.util.UUID;

/**
 * Qué registro concreto se auditó, sin contenido y sin campos libres.
 *
 * <p>Una consulta por id y un listado son accesos distintos y se describen distinto: el primero
 * queda identificado por el id del paciente, el segundo por <strong>cuántos</strong> registros se
 * devolvieron. Por eso la variante es un tipo sellado y no dos campos anulables del mismo
 * registro: con {@code UUID id} más {@code Integer cantidad} habría que elegir cuál viene en
 * cada evento, y nada impediría enviar los dos —o los identificadores de todo un listado—.
 * Aquí el compilador exige una de las dos formas.</p>
 *
 * <p><strong>El listado no lleva identificadores a propósito.</strong> Registrar los ids de un
 * listado equivale a registrar el conjunto de pacientes de una clínica en cada consulta de
 * pantalla: crece sin límite y no añade nada a la pregunta que la auditoría responde. El conteo
 * sí: dice cuánto se expuso.</p>
 */
public sealed interface ObjetoAuditado {

    /**
     * Un único registro, identificado por su id.
     *
     * @param id identificador del registro auditado
     */
    record RegistroUnico(UUID id) implements ObjetoAuditado {

        /**
         * Exige el identificador: un evento de registro único sin id no dice sobre qué se accedió.
         */
        public RegistroUnico {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * Un conjunto de registros, descrito solo por su tamaño.
     *
     * @param cantidad cuántos registros se devolvieron; nunca cuáles
     */
    record ConjuntoDeRegistros(int cantidad) implements ObjetoAuditado {

        /**
         * Exige un conteo no negativo: un valor negativo no es un número de registros.
         */
        public ConjuntoDeRegistros {
            if (cantidad < 0) {
                throw new IllegalArgumentException("La cantidad de registros no puede ser negativa");
            }
        }
    }
}
