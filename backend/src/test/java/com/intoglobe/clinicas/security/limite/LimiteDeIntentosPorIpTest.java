package com.intoglobe.clinicas.security.limite;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.intoglobe.clinicas.security.limite.DecisionDeLimite;
import com.intoglobe.clinicas.security.limite.MotivoDeRechazo;
import com.intoglobe.clinicas.security.limite.RegistroDeIntentosPorIp;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El estado en memoria del límite del registro público: tres dimensiones, techo de memoria y un reloj
 * inyectable (H7, ADR-018).
 *
 * <p>Se prueba el limitador por su interfaz pública —{@code evaluar(ip)} y su decisión— y no su
 * almacenamiento: lo que importa es cuántas peticiones pasan, cuántas no, con qué motivo y cuántos
 * segundos se le piden al cliente antes de reintentar. La única excepción es
 * {@code ipsRegistradas()}, que existe para fijar que la memoria está acotada.</p>
 *
 * <p><strong>Las dimensiones por IP.</strong> La ventana corta frena un pico (un script que dispara
 * cien altas en un segundo) y la cuota diaria por IP frena la suma de una IP (el mismo script
 * espaciado, que la ventana corta no ve). <strong>La cuota global</strong> es la tercera y no depende
 * de la IP: es el techo del servicio, lo único que no se esquiva repartiendo intentos entre muchas
 * IP, y hoy el único tope honesto del número de clínicas nuevas por día mientras no exista
 * verificación de correo.</p>
 *
 * <p><strong>Ninguna prueba espera.</strong> El reloj es {@link RelojDePrueba}, así que la ventana se
 * repone avanzando el reloj, no durmiendo el hilo: una ventana de un minuto y una cuota de un día no
 * se pueden probar de otra forma sin volver la suite lenta y frágil.</p>
 */
class LimiteDeIntentosPorIpTest {

    private static final String IP = "203.0.113.10";
    private static final String OTRA_IP = "198.51.100.20";

    private final RelojDePrueba reloj = new RelojDePrueba();

    @Test
    @DisplayName("con el límite en N la petición N+1 se rechaza por la ventana corta y dice cuándo reintentar")
    void laPeticionNMasUnoSeRechazaPorLaVentanaCorta() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(3, 100, 1000, 100, reloj);

        assertThat(registro.evaluar(IP).permitido()).as("las tres primeras pasan").isTrue();
        assertThat(registro.evaluar(IP).permitido()).isTrue();
        assertThat(registro.evaluar(IP).permitido()).isTrue();

        DecisionDeLimite rechazo = registro.evaluar(IP);

        assertThat(rechazo.permitido()).as("la cuarta, no").isFalse();
        assertThat(rechazo.motivo()).isEqualTo(MotivoDeRechazo.VENTANA_CORTA);
        assertThat(rechazo.segundosParaReintentar())
                .as("la ventana corta dura un minuto, así que el reintento llega en ese plazo")
                .isBetween(1L, 60L);
    }

    @Test
    @DisplayName("dos IP distintas no se afectan entre sí")
    void dosIpDistintasNoSeAfectan() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(2, 100, 1000, 100, reloj);

        assertThat(registro.evaluar(IP).permitido()).isTrue();
        assertThat(registro.evaluar(IP).permitido()).isTrue();
        assertThat(registro.evaluar(IP).permitido()).isFalse();

        assertThat(registro.evaluar(OTRA_IP).permitido())
                .as("el límite es por IP: la saturación de una no toca a la otra")
                .isTrue();
    }

    @Test
    @DisplayName("la ventana se repone al avanzar el reloj, sin dormir el hilo")
    void laVentanaSeReponeAlAvanzarElReloj() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(2, 100, 1000, 100, reloj);

        assertThat(registro.evaluar(IP).permitido()).isTrue();
        assertThat(registro.evaluar(IP).permitido()).isTrue();
        assertThat(registro.evaluar(IP).permitido()).isFalse();

        reloj.avanzar(Duration.ofSeconds(61));

        assertThat(registro.evaluar(IP).permitido())
                .as("pasada la ventana de un minuto, la IP vuelve a tener sus intentos")
                .isTrue();
    }

    @Test
    @DisplayName("un rechazo no consume la ventana: los intentos rechazados no alargan el castigo")
    void losRechazosNoConsumenLaVentana() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(1, 100, 1000, 100, reloj);

        assertThat(registro.evaluar(IP).permitido()).isTrue();
        assertThat(registro.evaluar(IP).permitido()).isFalse();
        assertThat(registro.evaluar(IP).permitido()).isFalse();

        reloj.avanzar(Duration.ofSeconds(61));

        assertThat(registro.evaluar(IP).permitido())
                .as("los dos rechazos no cuentan como intentos: al vaciarse la ventana se vuelve a pasar")
                .isTrue();
    }

    @Test
    @DisplayName("la cuota diaria se agota aunque las peticiones estén espaciadas más que la ventana corta")
    void laCuotaDiariaSeAgotaConPeticionesEspaciadas() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(10, 3, 1000, 100, reloj);

        assertThat(registro.evaluar(IP).permitido()).isTrue();
        reloj.avanzar(Duration.ofMinutes(2));
        assertThat(registro.evaluar(IP).permitido()).isTrue();
        reloj.avanzar(Duration.ofMinutes(2));
        assertThat(registro.evaluar(IP).permitido()).isTrue();
        reloj.avanzar(Duration.ofMinutes(2));

        DecisionDeLimite rechazo = registro.evaluar(IP);

        assertThat(rechazo.permitido())
                .as("tres altas en un día espaciadas dos minutos: la ventana corta nunca se llenó")
                .isFalse();
        assertThat(rechazo.motivo()).isEqualTo(MotivoDeRechazo.CUOTA_DIARIA);
        assertThat(rechazo.segundosParaReintentar())
                .as("la cuota se repone con la ventana diaria, no con la de un minuto")
                .isGreaterThan(60L)
                .isLessThanOrEqualTo(Duration.ofHours(24).toSeconds());
    }

    @Test
    @DisplayName("la cuota diaria se repone sola cuando las peticiones salen de la ventana de 24 horas")
    void laCuotaDiariaSeReponeAlPasarElDia() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(1, 2, 1000, 100, reloj);

        assertThat(registro.evaluar(IP).permitido()).isTrue();
        reloj.avanzar(Duration.ofMinutes(5));
        assertThat(registro.evaluar(IP).permitido()).isTrue();
        reloj.avanzar(Duration.ofMinutes(5));
        assertThat(registro.evaluar(IP).permitido()).isFalse();

        reloj.avanzar(Duration.ofHours(24).plusMinutes(1));

        assertThat(registro.evaluar(IP).permitido())
                .as("pasado el día, la IP no arrastra la cuota de ayer")
                .isTrue();
    }

    @Test
    @DisplayName("la cuota global de altas se agota aunque cada intento venga de una IP distinta")
    void laCuotaGlobalDeAltasSeAgotaEntreIpDistintas() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(10, 100, 2, 100, reloj);

        assertThat(registro.evaluar(IP).permitido()).isTrue();
        assertThat(registro.evaluar(OTRA_IP).permitido()).isTrue();

        DecisionDeLimite rechazo = registro.evaluar("192.0.2.99");

        assertThat(rechazo.permitido())
                .as("ninguna IP llegó a su cuota: la que corta es la del servicio")
                .isFalse();
        assertThat(rechazo.motivo()).isEqualTo(MotivoDeRechazo.CUOTA_GLOBAL_DE_ALTAS);
        assertThat(rechazo.segundosParaReintentar())
                .as("el techo del servicio se repone con la ventana diaria")
                .isGreaterThan(60L);
    }

    @Test
    @DisplayName("la cuota global se repone al pasar el día y no depende de la IP")
    void laCuotaGlobalSeReponeAlPasarElDia() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(10, 100, 1, 100, reloj);

        assertThat(registro.evaluar(IP).permitido()).isTrue();
        assertThat(registro.evaluar(OTRA_IP).permitido()).isFalse();

        reloj.avanzar(Duration.ofHours(24).plusMinutes(1));

        assertThat(registro.evaluar("192.0.2.7").permitido())
                .as("un día después, la cuota del servicio vuelve a estar entera")
                .isTrue();
    }

    @Test
    @DisplayName("el mapa de IP está acotado: un diluvio de IP distintas no hace crecer la memoria")
    void elMapaDeIpsNoCreceMasAllaDelTecho() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(5, 100, 10_000, 5, reloj);

        for (int intento = 0; intento < 40; intento++) {
            assertThat(registro.evaluar("203.0.113." + intento).permitido())
                    .as("cada IP nueva entra en su propio cupo")
                    .isTrue();
        }

        assertThat(registro.ipsRegistradas())
                .as("solo viven las cinco últimas: al llegar al techo se descarta la menos usada")
                .isEqualTo(5);
    }

    @Test
    @DisplayName("llegar al techo de IP no borra la cuota global: el techo del servicio sigue en pie")
    void elTechoDeIpsNoBorraLaCuotaGlobal() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(10, 100, 3, 2, reloj);

        assertThat(registro.evaluar("203.0.113.1").permitido()).isTrue();
        assertThat(registro.evaluar("203.0.113.2").permitido()).isTrue();
        assertThat(registro.evaluar("203.0.113.3").permitido()).isTrue();
        assertThat(registro.ipsRegistradas()).as("el mapa ya descartó la primera IP").isEqualTo(2);

        DecisionDeLimite rechazo = registro.evaluar("203.0.113.4");

        assertThat(rechazo.motivo())
                .as("las IP descartadas no devuelven cupo: la cuota global vive fuera de ese mapa")
                .isEqualTo(MotivoDeRechazo.CUOTA_GLOBAL_DE_ALTAS);
    }

    @Test
    @DisplayName("una IP inactiva deja de ocupar sitio y no arrastra su cupo")
    void unaIpInactivaDejaDeOcuparSitio() {
        RegistroDeIntentosPorIp registro = new RegistroDeIntentosPorIp(5, 10, 10_000, 100, reloj);

        for (int intento = 0; intento < 40; intento++) {
            registro.evaluar("203.0.113." + intento);
        }
        assertThat(registro.ipsRegistradas()).as("cuarenta IP distintas se registran").isEqualTo(40);

        reloj.avanzar(Duration.ofDays(1).plusMinutes(5));
        registro.evaluar("192.0.2.1");

        assertThat(registro.ipsRegistradas())
                .as("las cuarenta quedaron fuera de la ventana diaria y se descartan; solo vive la nueva")
                .isEqualTo(1);
    }
}
