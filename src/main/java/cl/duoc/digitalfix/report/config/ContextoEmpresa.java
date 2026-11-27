package cl.duoc.digitalfix.report.config;

import java.util.Set;

/**
 * Contexto del usuario y empresa propagado por el BFF mediante cabeceras HTTP.
 */
public record ContextoEmpresa(
        String userOid,
        Long companyId,
        Set<String> roles,
        String correlacion
) {
    public boolean esAdmin() {
        return tieneRol("ADMIN");
    }

    /** ADMIN o SUPERVISOR: quienes gestionan las ordenes y reaccionan a las alertas. */
    public boolean gestiona() {
        return tieneRol("ADMIN") || tieneRol("SUPERVISOR");
    }

    private boolean tieneRol(String rol) {
        return roles != null && roles.stream()
                .anyMatch(r -> r.equalsIgnoreCase(rol) || r.equalsIgnoreCase("ROLE_" + rol));
    }
}