package com.intoglobe.clinicas.service;

import java.util.Arrays;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.request.RegistroRequest;
import com.intoglobe.clinicas.dto.response.PlanDisponibleResponse;
import com.intoglobe.clinicas.dto.response.RegistroResponse;
import com.intoglobe.clinicas.model.PlanTipo;

/**
 * Caso de uso público del onboarding: registrar una clínica y publicar el catálogo de planes.
 *
 * <p><strong>El alta es una sola transacción:</strong> la organización y su primer administrador se
 * confirman o se deshacen juntos, porque una clínica sin administración es un registro que nadie puede
 * usar. El {@code @Transactional} va aquí, en el caso de uso: los servicios de dominio abren su propia
 * transacción cuando se les llama por su cuenta, y al venir de aquí se suman a esta (propagación
 * {@code REQUIRED}), que es la que decide el desenlace.</p>
 *
 * <p><strong>No reimplementa nada:</strong> la organización la crea {@link OrganizacionService} —con su
 * plan y su slug único— y la cuenta {@link UsuarioService#crearAdministrador}, el mismo camino que el alta
 * administrativa de cuentas. La identidad del administrador la aporta el puerto de alta de identidad, así
 * que este caso de uso no cambia cuando ese puerto apunte a la plataforma
 * ({@code docs/limitacion-alta-de-cuentas-auth.md}).</p>
 *
 * <p>El catálogo de planes se publica desde {@link PlanTipo}, único lugar donde viven las etiquetas y los
 * límites.</p>
 */
@Service
public class OnboardingService {

    private final OrganizacionService organizacionService;
    private final UsuarioService usuarioService;

    public OnboardingService(OrganizacionService organizacionService, UsuarioService usuarioService) {
        this.organizacionService = organizacionService;
        this.usuarioService = usuarioService;
    }

    /**
     * Crea la organización y su primer administrador en una sola transacción.
     *
     * @param request datos validados del formulario: nombre de la clínica, plan, nombre y correo del
     *                administrador
     * @return el identificador y el nombre de la organización creada; nunca datos de autenticación
     */
    @Transactional
    public RegistroResponse registrar(RegistroRequest request) {
        var organizacion = organizacionService.crearParaRegistro(request.nombreClinica(), request.plan());
        usuarioService.crearAdministrador(organizacion, request.nombreAdmin(), request.correoAdmin());
        return new RegistroResponse(organizacion.getId(), organizacion.getNombre());
    }

    /**
     * Publica los planes contratables con su etiqueta y sus límites de producto.
     *
     * @return los planes del esquema, en el orden declarado en {@link PlanTipo}
     */
    @Transactional(readOnly = true)
    public List<PlanDisponibleResponse> listarPlanes() {
        return Arrays.stream(PlanTipo.values())
                .map(plan -> new PlanDisponibleResponse(
                        plan, plan.getEtiqueta(), plan.getMaxMedicos(), plan.getMaxConsultorios()))
                .toList();
    }
}
