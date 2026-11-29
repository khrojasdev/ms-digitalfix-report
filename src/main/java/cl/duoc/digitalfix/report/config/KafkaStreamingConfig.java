package cl.duoc.digitalfix.report.config;

import cl.duoc.digitalfix.report.streaming.EventoInvalido;
import cl.duoc.digitalfix.report.streaming.PropiedadesKafka;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Infraestructura de Kafka de report, separada de la logica.
 *
 * El cliente (bootstrap servers, deserializadores, consumer group, offsets)
 * esta en application.yml bajo spring.kafka. Aqui va lo que no se expresa con
 * propiedades:
 *
 * - Topicos que report produce: digitalfix.sla.alertas (compact,delete) y el
 *   .DLT de la actividad. KafkaAdmin los crea si faltan, con los mismos
 *   parametros que el script de digitalfix-infra.
 * - Manejo de errores del consumidor: reintentos con espera exponencial y
 *   despues dead letter topic. Un evento invalido o que no se pudo leer
 *   (JSON roto) va directo al .DLT: reintentarlo no lo arregla.
 * - Un productor que sabe enviar tanto objetos (las alertas, en JSON) como
 *   los bytes originales de un mensaje ilegible al .DLT.
 */
@Configuration
@ConditionalOnProperty(prefix = "digitalfix.kafka", name = "habilitado", havingValue = "true", matchIfMissing = true)
public class KafkaStreamingConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaStreamingConfig.class);

    @Bean
    public NewTopic topicoAlertasSla(PropiedadesKafka propiedades) {
        PropiedadesKafka.Topico t = propiedades.topicos().alertas();
        return TopicBuilder.name(t.nombre())
                .partitions(t.particiones())
                .replicas(t.replicas())
                // compact: queda el ultimo estado de cada alerta (clave ordenId:tipo);
                // delete: ademas se borra lo que tenga mas de 30 dias.
                .config(TopicConfig.CLEANUP_POLICY_CONFIG,
                        TopicConfig.CLEANUP_POLICY_COMPACT + "," + TopicConfig.CLEANUP_POLICY_DELETE)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(t.retencionMs()))
                .config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, String.valueOf(t.minReplicasSincronizadas()))
                .build();
    }

    @Bean
    public NewTopic topicoActividadDlt(PropiedadesKafka propiedades) {
        PropiedadesKafka.Topico t = propiedades.topicos().actividad();
        // Mismas particiones que el original: el mensaje fallido va a la misma particion.
        return TopicBuilder.name(t.dlt())
                .partitions(t.particiones())
                .replicas(t.replicas())
                .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(2 * t.retencionMs()))
                .config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, String.valueOf(t.minReplicasSincronizadas()))
                .build();
    }

    @Bean
    public ProducerFactory<Object, Object> kafkaProducerFactory(KafkaProperties kafka) {
        Map<String, Object> config = kafka.buildProducerProperties(null);
        config.remove(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG);
        config.remove(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG);
        return new DefaultKafkaProducerFactory<>(config, porTipo(), porTipo());
    }

    @Bean
    public KafkaTemplate<Object, Object> kafkaTemplate(ProducerFactory<Object, Object> fabrica) {
        return new KafkaTemplate<>(fabrica);
    }

    /** Spring Boot lo conecta a la fabrica de listeners (kafkaListenerContainerFactory). */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> kafka, PropiedadesKafka propiedades) {
        DeadLetterPublishingRecoverer haciaDlt = new DeadLetterPublishingRecoverer(kafka,
                (registro, error) -> new TopicPartition(registro.topic() + ".DLT", registro.partition()));

        PropiedadesKafka.Reintentos r = propiedades.reintentos();
        ExponentialBackOffWithMaxRetries espera = new ExponentialBackOffWithMaxRetries(r.maximo());
        espera.setInitialInterval(r.esperaMs());
        espera.setMultiplier(2.0);
        espera.setMaxInterval(r.esperaMs() * 8);

        DefaultErrorHandler manejador = new DefaultErrorHandler((registro, error) -> {
            log.error("[{}] particion {} offset {}: se envia al .DLT tras fallar ({})", registro.topic(),
                    registro.partition(), registro.offset(), causa(error));
            haciaDlt.accept(registro, error);
        }, espera);
        manejador.addNotRetryableExceptions(EventoInvalido.class);
        manejador.setRetryListeners((registro, error, intento) ->
                log.warn("[{}] particion {} offset {}: intento {} fallido ({})", registro.topic(),
                        registro.partition(), registro.offset(), intento, causa(error)));
        return manejador;
    }

    private static String causa(Throwable error) {
        Throwable raiz = error;
        while (raiz.getCause() != null && raiz.getCause() != raiz) {
            raiz = raiz.getCause();
        }
        return raiz.getClass().getSimpleName() + ": " + raiz.getMessage();
    }

    /**
     * Serializa segun el tipo: bytes tal cual (mensaje ilegible camino al
     * .DLT), texto como texto y cualquier otro objeto como JSON sin cabeceras
     * de tipo (cada consumidor tiene su propio DTO).
     */
    private static Serializer<Object> porTipo() {
        Map<Class<?>, Serializer<?>> delegados = new LinkedHashMap<>();
        delegados.put(byte[].class, new ByteArraySerializer());
        delegados.put(String.class, new StringSerializer());
        delegados.put(Object.class, new JsonSerializer<>().noTypeInfo());
        return new DelegatingByTypeSerializer(delegados, true);
    }
}
