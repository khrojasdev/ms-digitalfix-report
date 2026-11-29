package cl.duoc.digitalfix.report.envivo;

import cl.duoc.digitalfix.report.streaming.AlertaSlaEvento;

/** Salida de las alertas de SLA. La implementacion con Kafka esta en streaming. */
public interface AlertaPublisher {
    void publicar(AlertaSlaEvento alerta);
}
