package cl.duoc.digitalfix.report.envivo;

import cl.duoc.digitalfix.report.streaming.ActividadOrdenEvento;
import cl.duoc.digitalfix.report.streaming.ValidadorActividad;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;

/**
 * Lo que se hace con cada evento de actividad, separado de la mensajeria:
 * validar, actualizar el panel y revisar el SLA de la empresa.
 */
@Service
public class ProcesadorActividad {

    private static final Logger log = LoggerFactory.getLogger(ProcesadorActividad.class);

    /**
     * Al releer el topico desde el inicio llegan eventos de dias atras. Esos
     * solo rearman el panel; el SLA se revisa en la siguiente vuelta
     * programada, ya con el estado completo, para no levantar y resolver
     * alertas de estados que hace rato pasaron.
     */
    static final Duration RECIENTE = Duration.ofMinutes(2);

    private final ValidadorActividad validador;
    private final PanelEnVivoService panel;
    private final DetectorSla detector;
    private final Clock reloj;

    public ProcesadorActividad(ValidadorActividad validador, PanelEnVivoService panel, DetectorSla detector, Clock reloj) {
        this.validador = validador;
        this.panel = panel;
        this.detector = detector;
        this.reloj = reloj;
    }

    public void procesar(ActividadOrdenEvento evento) {
        validador.validar(evento);
        if (!panel.registrar(evento)) {
            log.info("Evento {} de la orden #{} ya procesado; se ignora.", evento.eventoId(), evento.ordenId());
            return;
        }
        if (evento.ocurridoEn().isAfter(reloj.instant().minus(RECIENTE))) {
            detector.revisar(evento.empresaId());
        }
    }
}
