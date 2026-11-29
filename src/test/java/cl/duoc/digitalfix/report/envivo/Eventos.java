package cl.duoc.digitalfix.report.envivo;

import cl.duoc.digitalfix.report.streaming.ActividadOrdenEvento;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/** Eventos de actividad como los publica workorders, para las pruebas. */
final class Eventos {

    private static final AtomicLong SECUENCIA = new AtomicLong();

    private Eventos() {
    }

    static ActividadOrdenEvento evento(long orden, long empresa, String anterior, String nuevo, String tecnico,
                                       String nota, Instant en) {
        return new ActividadOrdenEvento(1, "ev-" + SECUENCIA.incrementAndGet(), nuevo, orden, empresa, 3L, anterior,
                nuevo, tecnico == null ? null : 7L, tecnico, "oid-x", "Autor", nota, null, en, "corr");
    }

    static ActividadOrdenEvento creada(long orden, long empresa, Instant en) {
        return evento(orden, empresa, null, "CREADA", null, null, en);
    }
}
