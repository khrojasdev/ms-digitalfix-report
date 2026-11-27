package cl.duoc.digitalfix.report.envivo;

import cl.duoc.digitalfix.report.streaming.ActividadOrdenEvento;
import cl.duoc.digitalfix.report.web.dto.PanelEnVivoDto;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static cl.duoc.digitalfix.report.envivo.Eventos.creada;
import static cl.duoc.digitalfix.report.envivo.Eventos.evento;
import static org.assertj.core.api.Assertions.assertThat;

class PanelEnVivoServiceTest {

    private static final Instant INICIO = Instant.parse("2026-11-27T13:00:00Z");

    private final RelojDePrueba reloj = new RelojDePrueba(INICIO);
    private final PanelEnVivoService panel = new PanelEnVivoService(reloj);

    @Test
    void sigueElEstadoDeCadaOrdenAbiertaYSacaLasCerradas() {
        panel.registrar(creada(1, 5, INICIO));
        panel.registrar(creada(2, 5, INICIO));
        panel.registrar(evento(1, 5, "CREADA", "ASIGNADA", "Ana", null, INICIO.plusSeconds(600)));
        panel.registrar(evento(2, 5, "CREADA", "CANCELADA", null, "Ya no lo necesito", INICIO.plusSeconds(700)));
        reloj.avanzar(Duration.ofMinutes(15));

        PanelEnVivoDto foto = panel.panel(5L, List.of());
        assertThat(foto.abiertasPorEstado()).containsExactlyEntriesOf(java.util.Map.of("ASIGNADA", 1L));
        assertThat(foto.ultimaHora()).containsEntry("creadas", 2L).containsEntry("asignadas", 1L)
                .containsEntry("canceladas", 1L);
        assertThat(foto.minutosMedioHastaAsignar()).isEqualTo(10.0);
        assertThat(foto.ultimosEventos().get(0).estadoNuevo()).isEqualTo("CANCELADA");
    }

    @Test
    void cuentaLiberacionesYReasignacionesYListaLasOrdenesSinTecnico() {
        panel.registrar(creada(10, 5, INICIO));
        panel.registrar(evento(10, 5, "CREADA", "ASIGNADA", "Ana", null, INICIO.plusSeconds(60)));
        panel.registrar(evento(10, 5, "ASIGNADA", "EN_DESPLAZAMIENTO", "Ana", null, INICIO.plusSeconds(120)));
        panel.registrar(evento(10, 5, "EN_DESPLAZAMIENTO", "POR_REASIGNAR", "Ana", "Pinchazo", INICIO.plusSeconds(300)));
        reloj.avanzar(Duration.ofMinutes(8));

        PanelEnVivoDto foto = panel.panel(5L, List.of());
        assertThat(foto.ultimaHora()).containsEntry("liberadas", 1L);
        assertThat(foto.porReasignar()).singleElement().satisfies(o -> {
            assertThat(o.ordenId()).isEqualTo(10L);
            assertThat(o.liberadaPor()).isEqualTo("Ana");
            assertThat(o.motivo()).isEqualTo("Pinchazo");
            assertThat(o.minutosEsperando()).isEqualTo(3L);
        });

        panel.registrar(evento(10, 5, "POR_REASIGNAR", "ASIGNADA", "Luis", null, reloj.instant()));
        foto = panel.panel(5L, List.of());
        assertThat(foto.ultimaHora()).containsEntry("reasignadas", 1L).containsEntry("asignadas", 1L);
        assertThat(foto.porReasignar()).isEmpty();
        assertThat(foto.ultimosEventos().get(0).reasignacion()).isTrue();
    }

    @Test
    void unEventoRepetidoNoSeCuentaDosVeces() {
        ActividadOrdenEvento e = creada(20, 5, INICIO);
        assertThat(panel.registrar(e)).isTrue();
        assertThat(panel.registrar(e)).isFalse();
        assertThat(panel.panel(5L, List.of()).ultimaHora()).containsEntry("creadas", 1L);
    }

    @Test
    void unEventoMasViejoNoHaceRetrocederLaOrden() {
        panel.registrar(creada(30, 5, INICIO));
        panel.registrar(evento(30, 5, "ASIGNADA", "EN_DESPLAZAMIENTO", "Ana", null, INICIO.plusSeconds(600)));
        panel.registrar(evento(30, 5, "CREADA", "ASIGNADA", "Ana", null, INICIO.plusSeconds(300)));

        assertThat(panel.abiertas(5L)).singleElement().extracting(OrdenViva::estado).isEqualTo("EN_DESPLAZAMIENTO");
    }

    @Test
    void laUltimaHoraSeVaVaciandoYCadaEmpresaVeLoSuyo() {
        panel.registrar(creada(40, 5, INICIO));
        panel.registrar(creada(41, 6, INICIO));
        reloj.avanzar(Duration.ofMinutes(61));

        PanelEnVivoDto foto = panel.panel(5L, List.of());
        assertThat(foto.ultimaHora()).containsEntry("creadas", 0L);
        assertThat(foto.abiertasPorEstado()).containsEntry("CREADA", 1L);
        assertThat(foto.eventosPorMinuto()).hasSize(PanelEnVivoService.MINUTOS_EN_GRAFICO);
        assertThat(panel.abiertas(6L)).extracting(OrdenViva::ordenId).containsExactly(41L);
        assertThat(panel.panel(99L, List.of()).abiertasPorEstado()).isEmpty();
    }
}
