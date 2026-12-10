package com.intoglobe.clinicas.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.repository.OrganizacionRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

/** Unicidad del slug cuando el nombre tiene forma de UUID (H8). */
@ExtendWith(MockitoExtension.class)
class GeneradorDeSlugUnicidadTest {

    /** La MISMA forma que usa JwtAuthenticationFilter (tolera mayúsculas). */
    private static final Pattern FORMA_DE_UUID = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private static final String UUID_NOMBRE = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90";

    @Mock
    private OrganizacionRepository organizacionRepository;

    @InjectMocks
    private OrganizacionService servicio;

    private final List<Organizacion> guardados = new ArrayList<>();

    @BeforeEach
    void repositorioEnMemoria() {
        lenient().when(organizacionRepository.save(any(Organizacion.class))).thenAnswer(i -> {
            Organizacion o = i.getArgument(0);
            guardados.add(o);
            return o;
        });
        lenient().when(organizacionRepository.buscarPorSlug(anyString())).thenAnswer(i ->
                guardados.stream().filter(o -> o.getSlug().equals(i.getArgument(0))).findFirst());
    }

    @Test
    @DisplayName("PROBE: el sufijo no produce un slug duplicado ni con forma de UUID")
    void sufijoNoRompeLaUnicidad() {
        var uno = servicio.crearParaRegistro(UUID_NOMBRE, PlanTipo.SOLO);
        var dos = servicio.crearParaRegistro(UUID_NOMBRE + "-clinica", PlanTipo.SOLO);
        var tres = servicio.crearParaRegistro(UUID_NOMBRE.toUpperCase(Locale.ROOT), PlanTipo.SOLO);
        var cuatro = servicio.crearParaRegistro(UUID_NOMBRE + " clinica", PlanTipo.SOLO);
        for (Organizacion o : List.of(uno, dos, tres, cuatro)) {
            System.out.println("H8|" + o.getNombre() + " -> " + o.getSlug());
            assertThat(FORMA_DE_UUID.matcher(o.getSlug()).matches())
                    .as("slug con forma de UUID: " + o.getSlug()).isFalse();
            assertThat(o.getSlug().length()).isLessThanOrEqualTo(60);
        }
        assertThat(guardados).extracting(Organizacion::getSlug).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("PROBE: el alta repetida de un nombre normal sigue desambiguando con -2, -3")
    void nombresNormalesSiguenIgual() {
        var a = servicio.crearParaRegistro("Clínica San Rafael", PlanTipo.CLINICA);
        var b = servicio.crearParaRegistro("Clinica san rafael", PlanTipo.CLINICA);
        var c = servicio.crearParaRegistro("Clínica San Rafael", PlanTipo.CLINICA);
        System.out.println("H8-normal|" + a.getSlug() + "|" + b.getSlug() + "|" + c.getSlug());
        assertThat(a.getSlug()).isEqualTo("clinica-san-rafael");
        assertThat(b.getSlug()).isEqualTo("clinica-san-rafael-2");
        assertThat(c.getSlug()).isEqualTo("clinica-san-rafael-3");
    }
}
