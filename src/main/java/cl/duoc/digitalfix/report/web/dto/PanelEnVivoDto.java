package cl.duoc.digitalfix.report.web.dto;

import cl.duoc.digitalfix.report.streaming.AlertaSlaEvento;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * GET /api/reports/en-vivo: foto del panel en tiempo real de la empresa,
 * armada con los eventos de Kafka.
 *
 * @param abiertasPorEstado ordenes abiertas en cada estado, ahora
 * @param ultimaHora cuantas se crearon, asignaron, reasignaron, liberaron,
 *        cerraron y cancelaron en la ultima hora
 * @param eventosPorMinuto eventos de los ultimos 15 minutos, minuto a minuto
 * @param minutosMedioHastaAsignar en la ultima hora; null si no hubo asignaciones
 * @param porReasignar ordenes que un tecnico libero y esperan otro tecnico
 */
public record PanelEnVivoDto(
        Long empresaId,
        Instant generadoEn,
        int ventanaMinutos,
        Map<String, Long> abiertasPorEstado,
        Map<String, Long> ultimaHora,
        List<Punto> eventosPorMinuto,
        Double minutosMedioHastaAsignar,
        List<OrdenSinTecnico> porReasignar,
        List<AlertaSlaEvento> alertasActivas,
        List<EventoResumen> ultimosEventos
) {
    public static PanelEnVivoDto vacio(Long empresaId, Instant ahora, int ventanaMinutos, List<AlertaSlaEvento> alertas) {
        return new PanelEnVivoDto(empresaId, ahora, ventanaMinutos, Map.of(), Map.of(), List.of(), null, List.of(),
                alertas, List.of());
    }

    public record Punto(Instant minuto, long eventos) {
    }

    public record OrdenSinTecnico(Long ordenId, String liberadaPor, String motivo, long minutosEsperando) {
    }

    public record EventoResumen(Long ordenId, String estadoAnterior, String estadoNuevo, boolean reasignacion,
                                String tecnicoNombre, String autorNombre, String nota, Instant ocurridoEn) {
    }
}
