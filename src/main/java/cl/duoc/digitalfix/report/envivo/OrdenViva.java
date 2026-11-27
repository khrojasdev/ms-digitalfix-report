package cl.duoc.digitalfix.report.envivo;

import java.time.Instant;

/**
 * Una orden abierta tal como la ve el panel en vivo: en que estado esta y
 * desde cuando. Las cerradas y canceladas salen del panel.
 *
 * @param desde cuando entro al estado actual (hora del evento, no de su lectura)
 * @param tecnicoNombre el tecnico a cargo o, si esta POR_REASIGNAR, el que la libero
 * @param nota el ultimo comentario del cambio (en POR_REASIGNAR, el motivo)
 */
public record OrdenViva(Long ordenId, Long empresaId, Long servicioId, String estado, Instant desde,
                        Instant creadaEn, String tecnicoNombre, String nota) {
}
