package cl.duoc.digitalfix.report.streaming;

/**
 * El evento no cumple el contrato (faltan datos o es de una version que no se
 * conoce). No se reintenta: va directo al .DLT, porque reintentarlo no lo
 * arregla.
 */
public class EventoInvalido extends RuntimeException {
    public EventoInvalido(String mensaje) {
        super(mensaje);
    }
}
