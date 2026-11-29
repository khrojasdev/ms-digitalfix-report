package cl.duoc.digitalfix.report.web;

import cl.duoc.digitalfix.report.envivo.DetectorSla;
import cl.duoc.digitalfix.report.envivo.PanelEnVivoService;
import cl.duoc.digitalfix.report.service.ContextoService;
import cl.duoc.digitalfix.report.streaming.AlertaSlaEvento;
import cl.duoc.digitalfix.report.web.dto.PanelEnVivoDto;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Metricas en tiempo real (vienen de Kafka, no de la base). Los indicadores
 * historicos siguen en {@link ReporteController}.
 */
@RestController
@RequestMapping("/api/reports")
public class PanelEnVivoController {

    private final PanelEnVivoService panel;
    private final DetectorSla detector;
    private final ContextoService contexto;

    public PanelEnVivoController(PanelEnVivoService panel, DetectorSla detector, ContextoService contexto) {
        this.panel = panel;
        this.detector = detector;
        this.contexto = contexto;
    }

    /** GET /api/reports/en-vivo: la foto actual del panel de la empresa. */
    @GetMapping("/en-vivo")
    public PanelEnVivoDto enVivo() {
        Long empresa = contexto.exigirEmpresaGestion();
        return panel.panel(empresa, detector.activas(empresa));
    }

    /** GET /api/reports/alertas-sla: las alertas de SLA activas de la empresa. */
    @GetMapping("/alertas-sla")
    public List<AlertaSlaEvento> alertas() {
        return detector.activas(contexto.exigirEmpresaGestion());
    }
}
