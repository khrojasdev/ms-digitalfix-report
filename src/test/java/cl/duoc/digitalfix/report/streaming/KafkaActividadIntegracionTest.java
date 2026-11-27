package cl.duoc.digitalfix.report.streaming;

import cl.duoc.digitalfix.report.envivo.OrdenViva;
import cl.duoc.digitalfix.report.envivo.PanelEnVivoService;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * De punta a punta contra un broker de Kafka embebido: el evento llega por el
 * topico, el consumer group lo procesa, el panel se actualiza y la alerta de
 * SLA sale por el otro topico. Lo que no se puede procesar termina en el .DLT.
 */
@SpringBootTest(properties = {
        "digitalfix.kafka.habilitado=true",
        "digitalfix.kafka.reconstruir-al-iniciar=false",
        "digitalfix.kafka.topicos.actividad.replicas=1",
        "digitalfix.kafka.topicos.actividad.min-replicas-sincronizadas=1",
        "digitalfix.kafka.topicos.alertas.replicas=1",
        "digitalfix.kafka.topicos.alertas.min-replicas-sincronizadas=1",
        "digitalfix.kafka.reintentos.maximo=2",
        "digitalfix.kafka.reintentos.espera-ms=10",
        "digitalfix.kafka.sla.revisar-cada-ms=3600000"
})
@EmbeddedKafka(partitions = 3, bootstrapServersProperty = "spring.kafka.bootstrap-servers",
        topics = {KafkaActividadIntegracionTest.ACTIVIDAD, KafkaActividadIntegracionTest.ACTIVIDAD + ".DLT",
                KafkaActividadIntegracionTest.ALERTAS})
@DirtiesContext
class KafkaActividadIntegracionTest {

    static final String ACTIVIDAD = "digitalfix.ordenes.actividad";
    static final String ALERTAS = "digitalfix.sla.alertas";

    @Autowired private KafkaTemplate<Object, Object> kafka;
    @Autowired private PanelEnVivoService panel;
    @Autowired private EmbeddedKafkaBroker broker;

    /** Mismo formato que publica ms-digitalfix-workorders. */
    private static String evento(String id, long orden, String empresa, String anterior, String nuevo, String nota) {
        return "{\"version\":1,\"eventoId\":\"" + id + "\",\"tipo\":\"" + nuevo + "\",\"ordenId\":" + orden
                + ",\"empresaId\":" + empresa + ",\"servicioId\":3,\"estadoAnterior\":"
                + (anterior == null ? "null" : "\"" + anterior + "\"") + ",\"estadoNuevo\":\"" + nuevo + "\",\"tecnicoId\":7,\"tecnicoNombre\":\"Ana\",\"autorId\":\"oid-ana\","
                + "\"autorNombre\":\"Ana\",\"nota\":\"" + nota + "\",\"ocurridoEn\":\"" + Instant.now()
                + "\",\"correlacionId\":\"corr-1\",\"campoNuevo\":\"se ignora\"}";
    }

    private void enviar(String clave, String json) throws Exception {
        kafka.send(ACTIVIDAD, clave, json).get(10, TimeUnit.SECONDS);
    }

    @Test
    void elEventoActualizaElPanelYLaLiberacionSaleComoAlerta() throws Exception {
        enviar("500", evento("ev-500", 500, "77", "EN_DESPLAZAMIENTO", "POR_REASIGNAR", "Pinchazo"));

        long limite = System.currentTimeMillis() + 30_000;
        while (panel.abiertas(77L).isEmpty() && System.currentTimeMillis() < limite) {
            Thread.sleep(100);
        }
        assertThat(panel.abiertas(77L)).extracting(OrdenViva::estado).containsExactly("POR_REASIGNAR");

        ConsumerRecord<String, String> alerta = esperarClave(ALERTAS, "500:SIN_TECNICO");
        assertThat(alerta.value()).contains("\"activa\":true").contains("Pinchazo");
    }

    @Test
    void unMensajeIlegibleVaAlDltSinDetenerAlConsumidor() throws Exception {
        enviar("roto", "{esto no es json");

        ConsumerRecord<String, String> enDlt = esperarClave(ACTIVIDAD + ".DLT", "roto");
        assertThat(enDlt.value()).isEqualTo("{esto no es json");
        assertThat(cabecera(enDlt, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(ACTIVIDAD);

        // El consumidor sigue: el siguiente evento se procesa.
        enviar("501", evento("ev-501", 501, "78", null, "CREADA", "x"));
        long limite = System.currentTimeMillis() + 30_000;
        while (panel.abiertas(78L).isEmpty() && System.currentTimeMillis() < limite) {
            Thread.sleep(100);
        }
        assertThat(panel.abiertas(78L)).hasSize(1);
    }

    @Test
    void unEventoSinEmpresaVaAlDltConElMotivo() throws Exception {
        enviar("sin-empresa", evento("ev-502", 502, "null", "CREADA", "ASIGNADA", "x"));

        ConsumerRecord<String, String> enDlt = esperarClave(ACTIVIDAD + ".DLT", "sin-empresa");
        // No se reintenta: va directo, con la excepcion que lo rechazo en las cabeceras.
        assertThat(List.of(String.valueOf(cabecera(enDlt, KafkaHeaders.DLT_EXCEPTION_FQCN)),
                String.valueOf(cabecera(enDlt, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN))))
                .contains(EventoInvalido.class.getName());
        assertThat(enDlt.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET)).isNotNull();
    }

    private static String cabecera(ConsumerRecord<String, String> registro, String nombre) {
        Header h = registro.headers().lastHeader(nombre);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    private ConsumerRecord<String, String> esperarClave(String topico, String clave) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "prueba-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        try (Consumer<String, String> consumidor =
                     new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            consumidor.subscribe(List.of(topico));
            long limite = System.currentTimeMillis() + 30_000;
            while (System.currentTimeMillis() < limite) {
                for (ConsumerRecord<String, String> registro : consumidor.poll(Duration.ofMillis(500))) {
                    if (clave.equals(registro.key())) {
                        return registro;
                    }
                }
            }
        }
        throw new AssertionError("No llego la clave " + clave + " al topico " + topico);
    }
}
