package cl.duoc.digitalfix.report.streaming;

import cl.duoc.digitalfix.report.envivo.ProcesadorActividad;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.ConsumerSeekAware;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Consumidor del topico digitalfix.ordenes.actividad, grupo
 * report-tiempo-real. Solo hace de puente: la logica esta en
 * {@link ProcesadorActividad}.
 *
 * - concurrency = 3: tres consumidores en el grupo, uno por particion.
 * - Confirmacion por registro (ack-mode record): el offset se confirma
 *   cuando el evento se proceso; si el servicio se cae a medio camino, al
 *   volver retoma desde ahi.
 * - Errores (KafkaStreamingConfig): reintentos con espera exponencial y,
 *   si no se puede, el mensaje va a digitalfix.ordenes.actividad.DLT.
 * - Al arrancar relee cada particion desde el inicio para rearmar el panel
 *   (el estado vive en memoria y Kafka guarda 7 dias); los duplicados se
 *   descartan por eventoId.
 */
@Component
@ConditionalOnProperty(prefix = "digitalfix.kafka", name = "habilitado", havingValue = "true", matchIfMissing = true)
public class ActividadOrdenListener implements ConsumerSeekAware {

    private static final Logger log = LoggerFactory.getLogger(ActividadOrdenListener.class);

    private final ProcesadorActividad procesador;
    private final boolean reconstruir;
    private final Set<TopicPartition> reconstruidas = ConcurrentHashMap.newKeySet();

    public ActividadOrdenListener(ProcesadorActividad procesador, PropiedadesKafka propiedades) {
        this.procesador = procesador;
        this.reconstruir = propiedades.reconstruirAlIniciar();
    }

    @KafkaListener(id = "report-actividad",
            topics = "${digitalfix.kafka.topicos.actividad.nombre}",
            groupId = "${digitalfix.kafka.grupo}",
            concurrency = "${digitalfix.kafka.concurrencia}")
    public void escuchar(ConsumerRecord<String, ActividadOrdenEvento> registro) {
        ActividadOrdenEvento evento = registro.value();
        if (evento != null && evento.correlacionId() != null) {
            MDC.put("correlacion", evento.correlacionId());
        }
        try {
            log.debug("[{}] particion {} offset {} clave {}: {}", registro.topic(), registro.partition(),
                    registro.offset(), registro.key(), evento == null ? null : evento.tipo());
            procesador.procesar(evento);
        } finally {
            MDC.remove("correlacion");
        }
    }

    @Override
    public void onPartitionsAssigned(Map<TopicPartition, Long> asignadas, ConsumerSeekCallback callback) {
        if (!reconstruir) {
            return;
        }
        // Solo la primera vez que esta instancia recibe la particion: en un
        // rebalanceo posterior el panel ya tiene sus eventos.
        List<TopicPartition> nuevas = asignadas.keySet().stream().filter(reconstruidas::add).toList();
        if (!nuevas.isEmpty()) {
            log.info("Rearmando el panel en vivo: se releen desde el inicio {}", nuevas);
            callback.seekToBeginning(nuevas);
        }
    }
}
