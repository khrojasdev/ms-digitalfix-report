package cl.duoc.digitalfix.report.envivo;

import cl.duoc.digitalfix.report.streaming.ActividadOrdenEvento;
import cl.duoc.digitalfix.report.streaming.AlertaSlaEvento;
import cl.duoc.digitalfix.report.web.dto.PanelEnVivoDto;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Estado en vivo de las ordenes de cada empresa, armado solo con los eventos
 * de Kafka (no consulta la base). No sabe nada de Kafka: el listener le
 * entrega eventos ya validados, y las pruebas lo usan directo.
 *
 * - Ordenes abiertas por estado y desde cuando estan en el.
 * - Lo que paso en la ultima hora: creadas, asignadas, reasignadas,
 *   liberadas, cerradas y canceladas, y los eventos por minuto.
 * - Tiempo medio desde que se crea una orden hasta que se asigna.
 * - Los ultimos eventos, para el feed del panel.
 *
 * Kafka entrega "al menos una vez": un evento repetido (por un reintento o
 * al releer el topico) se reconoce por su eventoId y no se cuenta dos veces.
 */
@Service
public class PanelEnVivoService {

    static final int VENTANA_MINUTOS = 60;
    static final int MINUTOS_EN_GRAFICO = 15;
    static final int ULTIMOS_EVENTOS = 20;
    private static final int MAX_IDS_RECORDADOS = 50_000;
    private static final Set<String> FINALES = Set.of("CERRADA", "CANCELADA");

    private final Clock reloj;
    private final Map<Long, PanelEmpresa> empresas = new ConcurrentHashMap<>();
    private final Set<String> procesados = Collections.newSetFromMap(new LinkedHashMap<String, Boolean>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> masAntiguo) {
            return size() > MAX_IDS_RECORDADOS;
        }
    });

    public PanelEnVivoService(Clock reloj) {
        this.reloj = reloj;
    }

    /** @return false si el evento ya se habia procesado (duplicado). */
    public boolean registrar(ActividadOrdenEvento evento) {
        synchronized (procesados) {
            if (!procesados.add(evento.eventoId())) {
                return false;
            }
        }
        return empresas.computeIfAbsent(evento.empresaId(), id -> new PanelEmpresa()).aplicar(evento, reloj.instant());
    }

    public Set<Long> empresas() {
        return Set.copyOf(empresas.keySet());
    }

    public List<OrdenViva> abiertas(Long empresaId) {
        PanelEmpresa panel = empresas.get(empresaId);
        return panel == null ? List.of() : panel.abiertas();
    }

    public PanelEnVivoDto panel(Long empresaId, List<AlertaSlaEvento> alertasActivas) {
        PanelEmpresa panel = empresas.get(empresaId);
        Instant ahora = reloj.instant();
        if (panel == null) {
            return PanelEnVivoDto.vacio(empresaId, ahora, VENTANA_MINUTOS, alertasActivas);
        }
        return panel.foto(empresaId, ahora, alertasActivas);
    }

    /** Categoria del evento para los contadores de la ultima hora. */
    static String categoria(ActividadOrdenEvento e) {
        return switch (e.estadoNuevo()) {
            case "CREADA" -> "creadas";
            case "ASIGNADA" -> e.esReasignacion() ? "reasignadas" : "asignadas";
            case "EN_DESPLAZAMIENTO" -> "enCamino";
            case "EN_EJECUCION" -> "iniciadas";
            case "POR_REASIGNAR" -> "liberadas";
            case "CERRADA" -> "cerradas";
            case "CANCELADA" -> "canceladas";
            default -> "otros";
        };
    }

    private static Instant aInstante(LocalDateTime fecha) {
        // workorders guarda la fecha de creacion en la hora local del servidor;
        // los contenedores de la solucion comparten la misma zona.
        return fecha == null ? null : fecha.atZone(ZoneId.systemDefault()).toInstant();
    }

    /** Estado de una empresa. Se sincroniza por empresa: dos empresas no se bloquean entre si. */
    private static final class PanelEmpresa {

        private final Map<Long, OrdenViva> abiertas = new HashMap<>();
        private final TreeMap<Long, Map<String, Long>> porMinuto = new TreeMap<>();
        private final Deque<Medicion> hastaAsignar = new ArrayDeque<>();
        private final Deque<PanelEnVivoDto.EventoResumen> ultimos = new ArrayDeque<>();

        synchronized boolean aplicar(ActividadOrdenEvento e, Instant ahora) {
            OrdenViva previa = abiertas.get(e.ordenId());
            if (previa != null && e.ocurridoEn().isBefore(previa.desde())) {
                // Mas viejo que lo que ya sabemos de la orden: no la hace retroceder.
                return false;
            }
            Instant creadaEn = previa != null ? previa.creadaEn()
                    : "CREADA".equals(e.estadoNuevo()) ? e.ocurridoEn()
                    : aInstante(e.ordenCreadaEn()) != null ? aInstante(e.ordenCreadaEn()) : e.ocurridoEn();

            if (FINALES.contains(e.estadoNuevo())) {
                abiertas.remove(e.ordenId());
            } else {
                abiertas.put(e.ordenId(), new OrdenViva(e.ordenId(), e.empresaId(), e.servicioId(), e.estadoNuevo(),
                        e.ocurridoEn(), creadaEn, e.tecnicoNombre(), e.nota()));
            }

            if ("ASIGNADA".equals(e.estadoNuevo()) && "CREADA".equals(e.estadoAnterior())) {
                hastaAsignar.addLast(new Medicion(e.ocurridoEn(),
                        Math.max(0, Duration.between(creadaEn, e.ocurridoEn()).toSeconds() / 60.0)));
            }
            if (!e.ocurridoEn().isBefore(ahora.minus(Duration.ofMinutes(VENTANA_MINUTOS)))) {
                porMinuto.computeIfAbsent(e.ocurridoEn().getEpochSecond() / 60, m -> new HashMap<>())
                        .merge(categoria(e), 1L, Long::sum);
            }
            ultimos.addFirst(new PanelEnVivoDto.EventoResumen(e.ordenId(), e.estadoAnterior(), e.estadoNuevo(),
                    e.esReasignacion(), e.tecnicoNombre(), e.autorNombre(), e.nota(), e.ocurridoEn()));
            while (ultimos.size() > ULTIMOS_EVENTOS) {
                ultimos.removeLast();
            }
            podar(ahora);
            return true;
        }

        synchronized List<OrdenViva> abiertas() {
            return List.copyOf(abiertas.values());
        }

        synchronized PanelEnVivoDto foto(Long empresaId, Instant ahora, List<AlertaSlaEvento> alertas) {
            podar(ahora);

            Map<String, Long> porEstado = new TreeMap<>();
            abiertas.values().forEach(o -> porEstado.merge(o.estado(), 1L, Long::sum));

            Map<String, Long> ultimaHora = new LinkedHashMap<>();
            for (String c : List.of("creadas", "asignadas", "reasignadas", "enCamino", "iniciadas", "liberadas",
                    "cerradas", "canceladas")) {
                ultimaHora.put(c, 0L);
            }
            porMinuto.values().forEach(m -> m.forEach((c, n) -> ultimaHora.merge(c, n, Long::sum)));

            long minutoActual = ahora.getEpochSecond() / 60;
            List<PanelEnVivoDto.Punto> grafico = new ArrayList<>(MINUTOS_EN_GRAFICO);
            for (long m = minutoActual - MINUTOS_EN_GRAFICO + 1; m <= minutoActual; m++) {
                Map<String, Long> delMinuto = porMinuto.get(m);
                long total = delMinuto == null ? 0 : delMinuto.values().stream().mapToLong(Long::longValue).sum();
                grafico.add(new PanelEnVivoDto.Punto(Instant.ofEpochSecond(m * 60), total));
            }

            Double medio = hastaAsignar.isEmpty() ? null
                    : Math.round(hastaAsignar.stream().mapToDouble(Medicion::minutos).average().orElse(0) * 10) / 10.0;

            List<PanelEnVivoDto.OrdenSinTecnico> porReasignar = abiertas.values().stream()
                    .filter(o -> "POR_REASIGNAR".equals(o.estado()))
                    .sorted((a, b) -> a.desde().compareTo(b.desde()))
                    .map(o -> new PanelEnVivoDto.OrdenSinTecnico(o.ordenId(), o.tecnicoNombre(), o.nota(),
                            Math.max(0, Duration.between(o.desde(), ahora).toMinutes())))
                    .toList();

            return new PanelEnVivoDto(empresaId, ahora, VENTANA_MINUTOS, porEstado, ultimaHora, grafico, medio,
                    porReasignar, alertas, List.copyOf(ultimos));
        }

        private void podar(Instant ahora) {
            long limite = ahora.minus(Duration.ofMinutes(VENTANA_MINUTOS)).getEpochSecond() / 60;
            porMinuto.headMap(limite).clear();
            Instant desde = ahora.minus(Duration.ofMinutes(VENTANA_MINUTOS));
            while (!hastaAsignar.isEmpty() && hastaAsignar.peekFirst().en().isBefore(desde)) {
                hastaAsignar.removeFirst();
            }
        }
    }

    private record Medicion(Instant en, double minutos) {
    }
}
