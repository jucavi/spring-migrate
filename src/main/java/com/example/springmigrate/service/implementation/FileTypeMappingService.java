package com.example.springmigrate.service.implementation;

import com.example.springmigrate.config.utils.ApiUrl;
import com.example.springmigrate.service.IFileTypeLogicalService;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;

/**
 * Resolves the extension registered for a mimeType.
 * <p>
 * The mapping is loaded lazily: the first HTTP call to the API only happens on the first
 * invocation of {@link #getFileExtension(String)}, not when this bean is created. This lets the
 * application start and print CLI usage/help even when the backend is temporarily unreachable,
 * deferring any failure to the point it actually matters (the first file that needs its extension
 * resolved).
 */
@Component
@Log4j2
public class FileTypeMappingService {

    private final IFileTypeLogicalService service;
    private final ApiUrl apiUrl;
    private volatile Map<String, String> types;

    public FileTypeMappingService(IFileTypeLogicalService service, ApiUrl apiUrl) {
        this.service = service;
        this.apiUrl = apiUrl;
    }

    /**
     * Returns the extension registered for a mimeType, or {@code null} if there is no entry for
     * it. Never throws for a missing/unmapped mimeType; callers must treat {@code null} as
     * "extension unknown", not as an error.
     */
    public String getFileExtension(String mimeType) {
        return getTypes().get(mimeType);
    }

    private Map<String, String> getTypes() {
        Map<String, String> local = types;

        if (local == null) {
            synchronized (this) {
                local = types;
                if (local == null) {
                    local = loadTypes();
                    types = local;
                }
            }
        }

        return local;
    }

    private Map<String, String> loadTypes() {
        try {
            Map<String, String> loaded = service.findAllFileTypes();
            log.info("Catálogo de tipos de archivo cargado desde la API ({} entradas).", loaded.size());
            return loaded;

        } catch (IOException ex) {
            // Se cachea un mapa vacío a propósito: evita reintentar la llamada a la API por cada
            // archivo si el backend está caído, y deja rastro claro de por qué no hay extensiones.
            log.error("No se pudo cargar el catálogo de tipos de archivo (mimeType -> extensión) desde '{}'. " +
                    "La migración continuará, pero no podrá determinar extensiones para ningún archivo hasta " +
                    "que el backend esté disponible y se reinicie el proceso. Verifique que la API esté arriba " +
                    "y accesible en esa URL. Causa: {}", apiUrl.getBaseUrl(), ex.getMessage());
            return Collections.emptyMap();
        }
    }
}