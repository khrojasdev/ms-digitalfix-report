package cl.duoc.digitalfix.report.streaming;

import java.time.Instant;

/**
 * Evento del topico digitalfix.sla.alertas.
 *
 * La clave del mensaje es {@link #clave()} = "ordenId:tipo". El topico es
 * compact,delete: Kafka conserva el ultimo mensaje de cada clave, asi quien
 * lo lea desde el inicio ve el estado actual de cada alerta (activa o
 * resuelta) sin recorrer toda la historia.
 *
 * @param activa true al detectarse, false cuando la orden sale del estado
 *        que la provoco
 * @param severidad MEDIA al pasar el limite, ALTA al pasar el doble (o si la
 *        orden quedo sin tecnico)
 */
public record AlertaSlaEvento(
        int version,
        String tipo,
        String severidad,
        boolean activa,
        Long ordenId,
        Long empresaId,
        String estado,
        long minutosEnEstado,
        int limiteMinutos,
        String tecnicoNombre,
        String mensaje,
        Instant detectadaEn
) {
    public static final int VERSION_ACTUAL = 1;

    public String clave() {
        return ordenId + ":" + tipo;
    }

    public AlertaSlaEvento resuelta(Instant ahora) {
        return new AlertaSlaEvento(version, tipo, severidad, false, ordenId, empresaId, estado, minutosEnEstado,
                limiteMinutos, tecnicoNombre, "Resuelta: la orden #" + ordenId + " ya no esta " + estado + ".", ahora);
    }
}
