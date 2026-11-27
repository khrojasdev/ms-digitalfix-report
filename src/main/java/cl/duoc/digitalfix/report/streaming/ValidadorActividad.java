package cl.duoc.digitalfix.report.streaming;

import org.springframework.stereotype.Component;

import java.util.Set;

/** Revisa que un evento de actividad se pueda procesar antes de tocar el panel. */
@Component
public class ValidadorActividad {

    static final Set<String> ESTADOS = Set.of("CREADA", "ASIGNADA", "EN_DESPLAZAMIENTO", "EN_EJECUCION",
            "CERRADA", "CANCELADA", "POR_REASIGNAR");

    public void validar(ActividadOrdenEvento evento) {
        if (evento == null) {
            throw new EventoInvalido("Mensaje vacio.");
        }
        if (evento.version() < 1 || evento.version() > ActividadOrdenEvento.VERSION_SOPORTADA) {
            throw new EventoInvalido("Version de esquema " + evento.version() + " no soportada (se conoce hasta la "
                    + ActividadOrdenEvento.VERSION_SOPORTADA + ").");
        }
        if (evento.eventoId() == null || evento.eventoId().isBlank()) {
            throw new EventoInvalido("Falta eventoId.");
        }
        if (evento.ordenId() == null || evento.empresaId() == null) {
            throw new EventoInvalido("Faltan ordenId o empresaId en el evento " + evento.eventoId() + ".");
        }
        if (evento.estadoNuevo() == null || !ESTADOS.contains(evento.estadoNuevo())) {
            throw new EventoInvalido("Estado desconocido '" + evento.estadoNuevo() + "' en el evento "
                    + evento.eventoId() + ".");
        }
        if (evento.ocurridoEn() == null) {
            throw new EventoInvalido("Falta ocurridoEn en el evento " + evento.eventoId() + ".");
        }
    }
}
