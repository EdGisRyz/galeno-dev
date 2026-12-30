package com.intoglobe.clinicas.repository;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V16 agrega un trigger de PostgreSQL ({@code BEFORE UPDATE}) que bloquea cualquier cambio sobre una
 * {@code nota_consulta} ya cerrada. H2 —la base del resto de la suite, ver {@code
 * application-test.properties}— no interpreta {@code LANGUAGE plpgsql} ni la sintaxis de {@code CREATE
 * TRIGGER ... EXECUTE FUNCTION} de Postgres, así que esta es la única prueba del proyecto que corre
 * contra un Postgres real, levantado con Testcontainers: lo que confirma es exactamente lo que
 * {@code NotaConsultaServiceTest} no puede, porque solo prueba el servicio, no la base.
 */
@Testcontainers
class NotaConsultaInmutabilidadTriggerTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    private static Connection conexion;

    @BeforeAll
    static void migrarYConectar() throws SQLException {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration", "classpath:db/migration-postgres")
                .load()
                .migrate();
        conexion = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        conexion.setAutoCommit(true);
    }

    @AfterAll
    static void cerrarConexion() throws SQLException {
        if (conexion != null) {
            conexion.close();
        }
    }

    @Test
    @DisplayName("un UPDATE directo sobre un borrador (sin cerrar) tiene éxito")
    void unUpdateSobreUnBorradorTieneExito() throws SQLException {
        var notaId = insertarNota(false);

        assertThatCode(() -> actualizarContenido(notaId, "contenido editado"))
                .as("la inmutabilidad empieza al cerrar; el borrador se sigue editando")
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("un UPDATE directo sobre una nota cerrada lo rechaza el trigger, no solo el servicio")
    void unUpdateSobreUnaNotaCerradaFalla() throws SQLException {
        var notaId = insertarNota(true);

        assertThatThrownBy(() -> actualizarContenido(notaId, "contenido reescrito"))
                .as("el trigger es la última palabra: ni el servicio ni un cliente SQL directo la saltan")
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("inmutable");
    }

    @Test
    @DisplayName("un UPDATE sin cambios sobre una nota cerrada no falla: el cierre idempotente no se rompe")
    void unUpdateSinCambiosSobreUnaNotaCerradaNoFalla() throws SQLException {
        var notaId = insertarNota(true);
        var contenidoVigente = "contenido original de la prueba";

        assertThatCode(() -> actualizarContenido(notaId, contenidoVigente))
                .as("reescribir con el mismo valor no es una mutación real")
                .doesNotThrowAnyException();
    }

    private void actualizarContenido(UUID notaId, String contenido) throws SQLException {
        try (var sentencia = conexion.prepareStatement(
                "UPDATE nota_consulta SET contenido = ? WHERE id = ?")) {
            sentencia.setString(1, contenido);
            sentencia.setObject(2, notaId);
            sentencia.executeUpdate();
        }
    }

    /** Arma la cadena mínima —organización, consultorio, médico, paciente, usuario, cita— y la nota. */
    private UUID insertarNota(boolean cerrada) throws SQLException {
        var organizacionId = UUID.randomUUID();
        var consultorioId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var pacienteId = UUID.randomUUID();
        var usuarioId = UUID.randomUUID();
        var citaId = UUID.randomUUID();
        var notaId = UUID.randomUUID();

        ejecutar("INSERT INTO organizacion (id, nombre, plan) VALUES (?, ?, 'SOLO')", organizacionId,
                "Clínica de pruebas del trigger");
        ejecutar("INSERT INTO consultorio (id, organizacion_id, nombre) VALUES (?, ?, ?)",
                consultorioId, organizacionId, "Consultorio de pruebas");
        ejecutar("INSERT INTO medico (id, organizacion_id, consultorio_id, nombre) VALUES (?, ?, ?, ?)",
                medicoId, organizacionId, consultorioId, "Médico de pruebas");
        ejecutar("INSERT INTO paciente (id, organizacion_id, nombre) VALUES (?, ?, ?)",
                pacienteId, organizacionId, "Paciente de pruebas");
        ejecutar("INSERT INTO usuario (id, organizacion_id, medico_id, email, rol, auth_user_id) "
                + "VALUES (?, ?, ?, 'medico@prueba.test', 'MEDICO', ?)",
                usuarioId, organizacionId, medicoId, UUID.randomUUID());
        ejecutar("INSERT INTO cita (id, organizacion_id, paciente_id, medico_id, consultorio_id, "
                + "fecha_hora, duracion_min) VALUES (?, ?, ?, ?, ?, NOW(), 30)",
                citaId, organizacionId, pacienteId, medicoId, consultorioId);

        var cerradaEn = cerrada ? ", NOW()" : ", NULL";
        try (var sentencia = conexion.prepareStatement(
                "INSERT INTO nota_consulta (id, cita_id, autor_id, contenido, cerrada_en) "
                        + "VALUES (?, ?, ?, ?" + cerradaEn + ")")) {
            sentencia.setObject(1, notaId);
            sentencia.setObject(2, citaId);
            sentencia.setObject(3, usuarioId);
            sentencia.setString(4, "contenido original de la prueba");
            sentencia.executeUpdate();
        }
        return notaId;
    }

    private void ejecutar(String sql, Object... parametros) throws SQLException {
        try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            for (int i = 0; i < parametros.length; i++) {
                sentencia.setObject(i + 1, parametros[i]);
            }
            sentencia.executeUpdate();
        }
    }
}
