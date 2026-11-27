package cl.duoc.digitalfix.report.envivo;

import cl.duoc.digitalfix.report.streaming.AlertaSlaEvento;
import cl.duoc.digitalfix.report.streaming.PropiedadesKafka;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reaccion en tiempo real: vigila cuanto lleva cada orden abierta en su
 * estado y, si pasa el limite, publica una alerta en digitalfix.sla.alertas.
 * Cuando la orden sale de ese estado publica la misma alerta como resuelta
 * (misma clave, activa=false), y el topico compactado queda con el estado
 * actual de cada alerta.
 *
 * Revisa en dos momentos: apenas llega un evento reciente (una orden liberada
 * alerta en segundos) y cada {@code revisarCadaMs}, porque una orden que no
 * cambia no genera eventos y es justo la que se esta atrasando.
 */
@Component
public class DetectorSla {

    private static final Logger log = LoggerFactory.getLogger(DetectorSla.class);

    private final PanelEnVivoService panel;
    private final AlertaPublisher publicador;
    private final PropiedadesKafka.Sla sla;
    private final Clock reloj;
    private final Map<String, AlertaSlaEvento> activas = new ConcurrentHashMap<>();

    public DetectorSla(PanelEnVivoService panel, AlertaPublisher publicador, PropiedadesKafka propiedades, Clock reloj) {
        this.panel = panel;
        this.publicador = publicador;
        this.sla = propiedades.sla();
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${digitalfix.kafka.sla.revisar-cada-ms:30000}",
            initialDelayString = "${digitalfix.kafka.sla.revisar-cada-ms:30000}")
    public void revisarTodas() {
        panel.empresas().forEach(this::revisar);
    }

    /** @return las alertas que se publicaron en esta revision (nuevas, agravadas o resueltas). */
    public synchronized List<AlertaSlaEvento> revisar(Long empresaId) {
        Instant ahora = reloj.instant();
        List<AlertaSlaEvento> publicadas = new ArrayList<>();
        Set<String> vigentes = new HashSet<>();

        for (OrdenViva orden : panel.abiertas(empresaId)) {
            Regla regla = regla(orden.estado());
            if (regla == null) {
                continue;
            }
            long minutos = Math.max(0, Duration.between(orden.desde(), ahora).toMinutes());
            if (minutos < regla.limite()) {
                continue;
            }
            String severidad = regla.limite() == 0 || minutos >= 2L * regla.limite() ? "ALTA" : "MEDIA";
            AlertaSlaEvento alerta = new AlertaSlaEvento(AlertaSlaEvento.VERSION_ACTUAL, regla.tipo(), severidad, true,
                    orden.ordenId(), empresaId, orden.estado(), minutos, regla.limite(), orden.tecnicoNombre(),
                    mensaje(regla, orden, minutos), ahora);
            vigentes.add(alerta.clave());
            AlertaSlaEvento previa = activas.get(alerta.clave());
            if (previa == null || !previa.severidad().equals(severidad)) {
                activas.put(alerta.clave(), alerta);
                publicar(alerta, publicadas);
            }
        }

        for (Iterator<AlertaSlaEvento> it = activas.values().iterator(); it.hasNext(); ) {
            AlertaSlaEvento alerta = it.next();
            if (alerta.empresaId().equals(empresaId) && !vigentes.contains(alerta.clave())) {
                it.remove();
                publicar(alerta.resuelta(ahora), publicadas);
            }
        }
        return publicadas;
    }

    public List<AlertaSlaEvento> activas(Long empresaId) {
        return activas.values().stream()
                .filter(a -> a.empresaId().equals(empresaId))
                .sorted(Comparator.comparing(AlertaSlaEvento::severidad).thenComparing(AlertaSlaEvento::detectadaEn))
                .toList();
    }

    private void publicar(AlertaSlaEvento alerta, List<AlertaSlaEvento> publicadas) {
        log.info("Alerta SLA {} [{}] orden #{} activa={}: {}", alerta.tipo(), alerta.severidad(), alerta.ordenId(),
                alerta.activa(), alerta.mensaje());
        publicador.publicar(alerta);
        publicadas.add(alerta);
    }

    private Regla regla(String estado) {
        return switch (estado) {
            case "CREADA" -> new Regla("SIN_ASIGNAR", sla.minutosSinAsignar());
            case "POR_REASIGNAR" -> new Regla("SIN_TECNICO", sla.minutosPorReasignar());
            case "EN_DESPLAZAMIENTO" -> new Regla("DESPLAZAMIENTO_EXCEDIDO", sla.minutosEnDesplazamiento());
            case "EN_EJECUCION" -> new Regla("EJECUCION_EXCEDIDA", sla.minutosEnEjecucion());
            default -> null;
        };
    }

    private static String mensaje(Regla regla, OrdenViva orden, long minutos) {
        String id = "#" + orden.ordenId();
        return switch (regla.tipo()) {
            case "SIN_ASIGNAR" -> "La orden " + id + " lleva " + minutos + " min sin tecnico asignado.";
            case "SIN_TECNICO" -> "La orden " + id + " quedo sin tecnico"
                    + (orden.tecnicoNombre() == null ? "" : ": " + orden.tecnicoNombre() + " la libero")
                    + (orden.nota() == null ? "" : " (" + orden.nota() + ")") + ". Hay que reasignarla.";
            case "DESPLAZAMIENTO_EXCEDIDO" -> (orden.tecnicoNombre() == null ? "El tecnico" : orden.tecnicoNombre())
                    + " lleva " + minutos + " min en camino a la orden " + id + ".";
            default -> "La orden " + id + " lleva " + minutos + " min en ejecucion.";
        };
    }

    private record Regla(String tipo, int limite) {
    }
}
