package cl.duoc.digitalfix.report.streaming;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parametros de streaming de report, centralizados en application.yml bajo
 * digitalfix.kafka. El codigo no escribe nombres de topicos ni limites a mano.
 *
 * @param grupo consumer group de report; cada instancia del servicio se reparte
 *        las particiones del topico con las demas del mismo grupo
 * @param concurrencia hilos consumidores por instancia (uno por particion)
 * @param reconstruirAlIniciar al arrancar relee el topico desde el inicio para
 *        rearmar el panel en memoria (Kafka conserva 7 dias de actividad)
 */
@ConfigurationProperties(prefix = "digitalfix.kafka")
public record PropiedadesKafka(Boolean habilitado, String grupo, Integer concurrencia, Boolean reconstruirAlIniciar,
                               Topicos topicos, Reintentos reintentos, Sla sla) {

    public PropiedadesKafka {
        habilitado = habilitado == null || habilitado;
        grupo = grupo == null ? "report-tiempo-real" : grupo;
        concurrencia = concurrencia == null ? 3 : concurrencia;
        reconstruirAlIniciar = reconstruirAlIniciar == null || reconstruirAlIniciar;
        topicos = topicos == null ? new Topicos(null, null) : topicos;
        reintentos = reintentos == null ? new Reintentos(null, null) : reintentos;
        sla = sla == null ? new Sla(null, null, null, null, null) : sla;
    }

    public record Topicos(Topico actividad, Topico alertas) {
        public Topicos {
            actividad = actividad == null
                    ? new Topico("digitalfix.ordenes.actividad", 3, (short) 3, 604_800_000L, 2) : actividad;
            alertas = alertas == null
                    ? new Topico("digitalfix.sla.alertas", 3, (short) 3, 2_592_000_000L, 2) : alertas;
        }
    }

    public record Topico(String nombre, int particiones, short replicas, long retencionMs, int minReplicasSincronizadas) {
        /** Topico de mensajes que no se pudieron procesar (dead letter topic). */
        public String dlt() {
            return nombre + ".DLT";
        }
    }

    /**
     * Fallas transitorias al procesar (por ejemplo, un error inesperado): se
     * reintenta {@code maximo} veces con espera exponencial desde
     * {@code esperaMs}; despues el mensaje va al .DLT.
     */
    public record Reintentos(Integer maximo, Long esperaMs) {
        public Reintentos {
            maximo = maximo == null ? 3 : maximo;
            esperaMs = esperaMs == null ? 1000L : esperaMs;
        }
    }

    /**
     * Cuanto puede estar una orden en cada estado antes de levantar una alerta
     * de SLA. Un limite de 0 alerta en cuanto la orden entra al estado.
     */
    public record Sla(Integer minutosSinAsignar, Integer minutosPorReasignar, Integer minutosEnDesplazamiento,
                      Integer minutosEnEjecucion, Long revisarCadaMs) {
        public Sla {
            minutosSinAsignar = minutosSinAsignar == null ? 30 : minutosSinAsignar;
            minutosPorReasignar = minutosPorReasignar == null ? 0 : minutosPorReasignar;
            minutosEnDesplazamiento = minutosEnDesplazamiento == null ? 90 : minutosEnDesplazamiento;
            minutosEnEjecucion = minutosEnEjecucion == null ? 240 : minutosEnEjecucion;
            revisarCadaMs = revisarCadaMs == null ? 30_000L : revisarCadaMs;
        }
    }
}
