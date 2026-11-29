package cl.duoc.digitalfix.report.service;

import cl.duoc.digitalfix.report.config.ContextoEmpresa;
import cl.duoc.digitalfix.report.config.ContextoEmpresaHolder;
import cl.duoc.digitalfix.report.error.AccesoDenegado;
import cl.duoc.digitalfix.report.error.SolicitudInvalida;
import org.springframework.stereotype.Service;

@Service
public class ContextoService {

    public ContextoEmpresa obtenerContextoObligatorio() {
        return ContextoEmpresaHolder.obtener()
                .orElseThrow(() -> new SolicitudInvalida("Falta la cabecera de contexto de empresa (X-Company-Id)"));
    }

    public Long exigirEmpresaAdmin() {
        ContextoEmpresa contexto = obtenerContextoObligatorio();
        if (!contexto.esAdmin()) {
            throw new AccesoDenegado("Acceso restringido exclusivamente al rol ADMIN");
        }
        return contexto.companyId();
    }

    /** Panel en vivo y alertas: ADMIN y SUPERVISOR, siempre de su empresa. */
    public Long exigirEmpresaGestion() {
        ContextoEmpresa contexto = obtenerContextoObligatorio();
        if (!contexto.gestiona()) {
            throw new AccesoDenegado("El panel en vivo es para los roles ADMIN y SUPERVISOR");
        }
        return contexto.companyId();
    }
}