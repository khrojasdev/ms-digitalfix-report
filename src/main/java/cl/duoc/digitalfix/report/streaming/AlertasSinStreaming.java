package cl.duoc.digitalfix.report.streaming;

import cl.duoc.digitalfix.report.envivo.AlertaPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Sin Kafka (digitalfix.kafka.habilitado=false) las alertas solo quedan en el log y en el panel. */
@Component
@ConditionalOnProperty(prefix = "digitalfix.kafka", name = "habilitado", havingValue = "false")
public class AlertasSinStreaming implements AlertaPublisher {

    private static final Logger log = LoggerFactory.getLogger(AlertasSinStreaming.class);

    @Override
    public void publicar(AlertaSlaEvento alerta) {
        log.debug("Kafka deshabilitado: alerta {} no publicada.", alerta.clave());
    }
}
