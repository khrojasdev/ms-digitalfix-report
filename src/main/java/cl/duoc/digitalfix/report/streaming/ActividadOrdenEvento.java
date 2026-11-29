package cl.duoc.digitalfix.report.streaming;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * DTO propio de report para el topico digitalfix.ordenes.actividad. Es el
 * mismo contrato que publica ms-digitalfix-workorders; los campos que report
 * no conoce se ignoran, asi workorders puede agregar campos sin romperlo.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ActividadOrdenEvento(
        int version,
        String eventoId,
        String tipo,
        Long ordenId,
        Long empresaId,
        Long servicioId,
        String estadoAnterior,
        String estadoNuevo,
        Long tecnicoId,
        String tecnicoNombre,
        String autorId,
        String autorNombre,
        String nota,
        LocalDateTime ordenCreadaEn,
        Instant ocurridoEn,
        String correlacionId
) {
    /** Versiones del esquema que este consumidor sabe leer. */
    public static final int VERSION_SOPORTADA = 1;

    /** Una reasignacion es una asignacion que llega desde otro tecnico o desde POR_REASIGNAR. */
    public boolean esReasignacion() {
        return "ASIGNADA".equals(estadoNuevo) && estadoAnterior != null && !"CREADA".equals(estadoAnterior);
    }
}
