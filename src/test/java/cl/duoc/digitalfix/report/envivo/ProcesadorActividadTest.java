package cl.duoc.digitalfix.report.envivo;

import cl.duoc.digitalfix.report.streaming.ActividadOrdenEvento;
import cl.duoc.digitalfix.report.streaming.AlertaSlaEvento;
import cl.duoc.digitalfix.report.streaming.EventoInvalido;
import cl.duoc.digitalfix.report.streaming.PropiedadesKafka;
import cl.duoc.digitalfix.report.streaming.ValidadorActividad;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static cl.duoc.digitalfix.report.envivo.Eventos.evento;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProcesadorActividadTest {

    private static final Instant AHORA = Instant.parse("2026-11-27T13:00:00Z");

    private final RelojDePrueba reloj = new RelojDePrueba(AHORA);
    private final PanelEnVivoService panel = new PanelEnVivoService(reloj);
    private final List<AlertaSlaEvento> alertas = new ArrayList<>();
    private final DetectorSla detector = new DetectorSla(panel, alertas::add,
            new PropiedadesKafka(false, null, null, null, null, null, null), reloj);
    private final ProcesadorActividad procesador = new ProcesadorActividad(new ValidadorActividad(), panel, detector, reloj);

    @Test
    void unaLiberacionRecienteAlertaEnElMismoMomento() {
        procesador.procesar(evento(1, 5, "EN_DESPLAZAMIENTO", "POR_REASIGNAR", "Ana", "Pinchazo", AHORA));
        assertThat(alertas).extracting(AlertaSlaEvento::tipo).containsExactly("SIN_TECNICO");
    }

    @Test
    void alReleerEventosViejosSoloRearmaElPanel() {
        procesador.procesar(evento(2, 5, "EN_DESPLAZAMIENTO", "POR_REASIGNAR", "Ana", "Pinchazo",
                AHORA.minus(Duration.ofDays(2))));
        assertThat(alertas).isEmpty();
        assertThat(panel.abiertas(5L)).hasSize(1);
    }

    @Test
    void rechazaEventosQueNoCumplenElContrato() {
        ActividadOrdenEvento sinEmpresa = new ActividadOrdenEvento(1, "ev-a", "CREADA", 1L, null, 3L, null, "CREADA",
                null, null, "oid", "Autor", null, null, AHORA, null);
        ActividadOrdenEvento versionNueva = new ActividadOrdenEvento(2, "ev-b", "CREADA", 1L, 5L, 3L, null, "CREADA",
                null, null, "oid", "Autor", null, null, AHORA, null);
        ActividadOrdenEvento estadoRaro = new ActividadOrdenEvento(1, "ev-c", "X", 1L, 5L, 3L, null, "PERDIDA",
                null, null, "oid", "Autor", null, null, AHORA, null);

        assertThatThrownBy(() -> procesador.procesar(null)).isInstanceOf(EventoInvalido.class);
        assertThatThrownBy(() -> procesador.procesar(sinEmpresa)).isInstanceOf(EventoInvalido.class)
                .hasMessageContaining("empresaId");
        assertThatThrownBy(() -> procesador.procesar(versionNueva)).isInstanceOf(EventoInvalido.class)
                .hasMessageContaining("Version");
        assertThatThrownBy(() -> procesador.procesar(estadoRaro)).isInstanceOf(EventoInvalido.class)
                .hasMessageContaining("PERDIDA");
        assertThat(panel.empresas()).isEmpty();
    }
}
