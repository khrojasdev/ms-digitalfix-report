package cl.duoc.digitalfix.report.streaming;

import cl.duoc.digitalfix.report.envivo.AlertaPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Productor del topico digitalfix.sla.alertas. Clave = "ordenId:tipo": la
 * compactacion deja el ultimo estado de cada alerta y todas las de una orden
 * caen en la misma particion.
 */
@Component
@ConditionalOnProperty(prefix = "digitalfix.kafka", name = "habilitado", havingValue = "true", matchIfMissing = true)
public class KafkaAlertaPublisher implements AlertaPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaAlertaPublisher.class);

    private final KafkaTemplate<Object, Object> kafka;
    private final String topico;

    public KafkaAlertaPublisher(KafkaTemplate<Object, Object> kafka, PropiedadesKafka propiedades) {
        this.kafka = kafka;
        this.topico = propiedades.topicos().alertas().nombre();
    }

    @Override
    public void publicar(AlertaSlaEvento alerta) {
        try {
            kafka.send(topico, alerta.clave(), alerta).whenComplete((resultado, error) -> {
                if (error != null) {
                    log.error("[{}] no se publico la alerta {}: {}", topico, alerta.clave(), error.getMessage());
                } else {
                    log.debug("[{}] alerta {} -> particion {} offset {}", topico, alerta.clave(),
                            resultado.getRecordMetadata().partition(), resultado.getRecordMetadata().offset());
                }
            });
        } catch (RuntimeException e) {
            log.error("[{}] no se pudo enviar la alerta {}: {}", topico, alerta.clave(), e.getMessage());
        }
    }
}
