package cl.duoc.digitalfix.report.envivo;

import cl.duoc.digitalfix.report.streaming.AlertaSlaEvento;
import cl.duoc.digitalfix.report.streaming.PropiedadesKafka;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static cl.duoc.digitalfix.report.envivo.Eventos.creada;
import static cl.duoc.digitalfix.report.envivo.Eventos.evento;
import static org.assertj.core.api.Assertions.assertThat;

class DetectorSlaTest {

    private static final Instant INICIO = Instant.parse("2026-11-27T13:00:00Z");

    private final RelojDePrueba reloj = new RelojDePrueba(INICIO);
    private final PanelEnVivoService panel = new PanelEnVivoService(reloj);
    private final List<AlertaSlaEvento> publicadas = new ArrayList<>();
    // Limites: 30 min sin asignar, alerta inmediata sin tecnico, 90 en camino, 240 en ejecucion.
    private final DetectorSla detector = new DetectorSla(panel, publicadas::add,
            new PropiedadesKafka(false, null, null, null, null, null, null), reloj);

    @Test
    void alertaUnaOrdenSinAsignarLaAgravaYLaResuelveAlAsignarla() {
        panel.registrar(creada(1, 5, INICIO));
        reloj.avanzar(Duration.ofMinutes(29));
        assertThat(detector.revisar(5L)).isEmpty();

        reloj.avanzar(Duration.ofMinutes(2));
        assertThat(detector.revisar(5L)).singleElement().satisfies(a -> {
            assertThat(a.tipo()).isEqualTo("SIN_ASIGNAR");
            assertThat(a.severidad()).isEqualTo("MEDIA");
            assertThat(a.activa()).isTrue();
            assertThat(a.clave()).isEqualTo("1:SIN_ASIGNAR");
        });
        // Sin cambios no se repite la alerta.
        reloj.avanzar(Duration.ofMinutes(1));
        assertThat(detector.revisar(5L)).isEmpty();

        reloj.avanzar(Duration.ofMinutes(30));
        assertThat(detector.revisar(5L)).singleElement().extracting(AlertaSlaEvento::severidad).isEqualTo("ALTA");

        panel.registrar(evento(1, 5, "CREADA", "ASIGNADA", "Ana", null, reloj.instant()));
        assertThat(detector.revisar(5L)).singleElement().satisfies(a -> {
            assertThat(a.activa()).isFalse();
            assertThat(a.clave()).isEqualTo("1:SIN_ASIGNAR");
        });
        assertThat(detector.activas(5L)).isEmpty();
    }

    @Test
    void unaOrdenLiberadaAlertaAlInstanteConElMotivo() {
        panel.registrar(creada(2, 5, INICIO));
        panel.registrar(evento(2, 5, "CREADA", "ASIGNADA", "Ana", null, INICIO));
        panel.registrar(evento(2, 5, "EN_DESPLAZAMIENTO", "POR_REASIGNAR", "Ana", "Pinchazo", INICIO));

        assertThat(detector.revisar(5L)).singleElement().satisfies(a -> {
            assertThat(a.tipo()).isEqualTo("SIN_TECNICO");
            assertThat(a.severidad()).isEqualTo("ALTA");
            assertThat(a.mensaje()).contains("Ana la libero").contains("Pinchazo");
        });
        assertThat(detector.activas(5L)).hasSize(1);
        assertThat(detector.activas(6L)).isEmpty();
    }

    @Test
    void unaOrdenCerradaResuelveSuAlerta() {
        panel.registrar(evento(3, 5, "ASIGNADA", "EN_DESPLAZAMIENTO", "Ana", null, INICIO));
        reloj.avanzar(Duration.ofMinutes(95));
        assertThat(detector.revisar(5L)).extracting(AlertaSlaEvento::tipo).containsExactly("DESPLAZAMIENTO_EXCEDIDO");

        panel.registrar(evento(3, 5, "EN_DESPLAZAMIENTO", "CANCELADA", null, null, reloj.instant()));
        assertThat(detector.revisar(5L)).extracting(AlertaSlaEvento::activa).containsExactly(false);
    }
}
