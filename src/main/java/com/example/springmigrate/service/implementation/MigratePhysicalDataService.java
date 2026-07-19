package com.example.springmigrate.service.implementation;

import com.example.springmigrate.config.utils.ApiUrl;
import com.example.springmigrate.dto.DirectoryNodeDto;
import com.example.springmigrate.dto.FileNodeDto;
import com.example.springmigrate.service.IDirectoryLogicalService;
import com.example.springmigrate.service.IFileLogicalService;
import lombok.extern.log4j.Log4j2;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Log4j2
public class MigratePhysicalDataService {

    private final IDirectoryLogicalService directoryLogicalService;
    private final IFileLogicalService fileLogicalService;
    private final FileTypeMappingService typeMappingService;
    private final ApiUrl apiUrl;

    /**
     * Constructor
     *
     * @param directoryLogicalService directory service
     * @param fileLogicalService      file service
     * @param typeMappingService      file type service
     * @param apiUrl                  API base URL, only used to enrich log messages
     */
    public MigratePhysicalDataService(
            IDirectoryLogicalService directoryLogicalService,
            IFileLogicalService fileLogicalService,
            FileTypeMappingService typeMappingService,
            ApiUrl apiUrl) {

        this.directoryLogicalService = directoryLogicalService;
        this.fileLogicalService = fileLogicalService;
        this.typeMappingService = typeMappingService;
        this.apiUrl = apiUrl;
    }

    /**
     * Create and keep database integrity from physical data
     *
     * @param directoryPath path to physical data
     * @throws IOException if an I/O error occurred
     */
    public void migrate(Path directoryPath) throws IOException {

        // reduce complex names
        // Directories with uuid and complex names
        directoryLogicalService.normalizeDirectoriesNames();
        traverseAndMigrate(directoryPath);
    }


    /**
     * Traverse directories and make migration. A failure processing one path (file or directory)
     * is logged and skipped so it doesn't abort the migration of its siblings.
     *
     * @param directoryPath directory path
     */
    private void traverseAndMigrate(Path directoryPath) {

        for (Path path : getPathList(directoryPath)) {
            try {

                if (Files.isRegularFile(path)) {
                    migrateFile(path);
                } else {
                    migrateDirectory(path);
                }

            } catch (FileAlreadyExistsException ex) {
                // Repeated filenames handled in getPathNameIfDuplicatedFile(Path, String, String)
                log.warn("Ya existe un archivo con ese nombre en el destino, se omite '{}'. Detalle: {}",
                        path, ex.getMessage());
            } catch (IllegalArgumentException ex) {
                log.error("Argumento inválido al procesar '{}'. Detalle: {}", path, ex.getMessage());
            } catch (IOException ex) {
                log.error("Error de E/S al comunicarse con la API ('{}') mientras se procesaba '{}'. " +
                        "Verifique la conectividad con el backend. Detalle: {}",
                        apiUrl.getBaseUrl(), path, ex.getMessage());
            } catch (NullPointerException ex) {
                log.error("Se encontró un valor nulo inesperado (NPE) al procesar '{}'. Esto casi siempre " +
                        "indica una inconsistencia entre el sistema de archivos y los datos remotos " +
                        "(por ejemplo, un identificador que ya no existe en el backend, o un directorio " +
                        "padre no resuelto). Revise el registro correspondiente en la API ('{}') antes de " +
                        "reintentar. Detalle: {}", path, apiUrl.getBaseUrl(), ex.getMessage(), ex);
            }
        }
    }

    /**
     * Migrates a single physical file: locates/creates its logical parent directory, resolves the
     * matching logical file record by UUID, deduplicates the target name, updates the logical
     * record and finally moves the physical file to match.
     *
     * @param path absolute path to a physical file
     * @throws IOException if an I/O error occurred talking to the API or moving the file
     */
    private void migrateFile(Path path) throws IOException {

        String physicalName = path.getFileName().toString();

        // Files always have a parent (could be a UUID name)
        Path directoryPathName = path.getParent().getFileName();

        if (directoryPathName == null) {
            log.error("El archivo '{}' está ubicado en la raíz del sistema de archivos y no tiene un " +
                    "directorio padre del que derivar el nombre lógico. Muévalo dentro de una carpeta antes " +
                    "de migrar. Se omite.", path);
            return;
        }

        Path directoryPathBase;
        try {
            directoryPathBase = path.getParent().getParent();
        } catch (NullPointerException ex) {
            directoryPathBase = Paths.get(System.getenv("SystemDrive"));
        }

        // Create logical directory from physical directory
        String dName = directoryPathName.toString();
        String dPathBase = directoryPathBase.toString();
        DirectoryNodeDto parent = directoryLogicalService.createDirectory(dName, dPathBase);

        if (parent == null || parent.getId() == null) {
            log.error("No se pudo crear ni encontrar el directorio lógico '{}' (ruta base '{}') en la API. " +
                    "Se omite el archivo '{}'.", dName, dPathBase, path);
            return;
        }

        if (!isValidUUID(physicalName)) {
            // Valid filename (not UUID): creation of new logical records for these is not
            // currently supported, kept here for future reference.
//            FileNodeDto file = new FileNodeDto();
//            file.setActive(true);
//            file.setName(physicalName);
//            file.setParentDirectoryId(parent.getId());
//            file.setMimeType(Files.probeContentType(path));
//
//            FileNodeDto created = fileLogicalService.createFile(file);
//
//            if (created == null) {
//                log.error("Unable to create '{}' database record.", file);
//            }
            log.error("El archivo '{}' no tiene un nombre físico UUID válido; se esperaba el identificador " +
                    "de un archivo lógico existente. Se omite (crear archivos nuevos no está soportado).", path);
            return;
        }

        FileNodeDto dto = fileLogicalService.findFileById(physicalName);

        if (dto == null) {
            log.error("No existe ningún registro lógico de archivo con id '{}' en la API ('{}') " +
                    "(ruta física: '{}'). Se omite; verifique que el UUID exista en el backend.",
                    physicalName, apiUrl.getBaseUrl(), path);
            return;
        }

        // Full path to physical file renamed
        // if already exist(with prefix (001-, 002, ...) and extension)
        Path filePathWithPrefix = getPathNameIfDuplicatedFile(path.getParent(), physicalName, getFilenameWithExtension(dto)); // extension added

        String filename = filePathWithPrefix.getFileName().toString();

        // Update properties
        dto.setName(filename);
        dto.setParentDirectoryId(parent.getId());

        // update file(logical) with actual physicalName
        FileNodeDto updated = fileLogicalService.updateFile(dto);

        if (updated == null) {
            log.error("No se pudo actualizar el registro lógico del archivo '{}' (id={}) en la API. " +
                    "El archivo físico no será movido/renombrado.", filename, dto.getId());
            return;
        }

        // update file(physical) with actual logic data updated
        Files.move(path, Paths.get(updated.getPathBase(), updated.getName()));
    }

    /**
     * Migrates a single physical directory: if its name is a valid UUID it's renamed on disk to
     * the matching logical name, then recurses into it.
     *
     * @param path absolute path to a physical directory
     */
    private void migrateDirectory(Path path) {

        String physicalName = path.getFileName().toString();

        if (isValidUUID(physicalName)) {
            path = renamePhysicalDirectoryNamedWithUUID(path);
        }

        traverseAndMigrate(path);
    }


    /**
     * Returns a list of paths denoting the files in the directory
     *
     * @param directoryPath directory path
     * @return list of paths denoting the files in the directory
     */
    @NotNull
    private static List<Path> getPathList(Path directoryPath) {

        if (!Files.isDirectory(directoryPath)) {
            return new ArrayList<>();
        }

        File[] children = new File(directoryPath.toString()).listFiles();

        if (children == null) {
            log.error("No se pudo listar el contenido del directorio '{}'. Verifique que el proceso tenga " +
                    "permisos de lectura sobre esta ruta, o que no haya sido eliminada durante la migración.",
                    directoryPath);
            return new ArrayList<>();
        }

        return Arrays.stream(children)
                .map(file -> Paths.get(file.getAbsolutePath()))
                .collect(Collectors.toList());
    }


    /**
     * Create complete file name with correct extension. Never returns {@code null}: if there is
     * no extension registered for the file's mimeType, the original name is returned unchanged
     * and a warning is logged.
     *
     * @param fileDto logical file
     * @return filename with correct extension
     */
    @NotNull
    private String getFilenameWithExtension(@NotNull FileNodeDto fileDto) {

        String filename = fileDto.getName();
        String mimeType = fileDto.getMimeType();
        String extension = typeMappingService.getFileExtension(mimeType);

        if (extension == null) {
            log.warn("No hay una extensión registrada en el catálogo de tipos de archivo para el mimeType " +
                    "'{}' del archivo lógico '{}' (id={}). Se conservará el nombre sin extensión; revise el " +
                    "catálogo de tipos de archivo en el backend si esto no es lo esperado.",
                    mimeType, filename, fileDto.getId());
            return filename;
        }

        if (!filename.endsWith(extension)) {
            return filename.concat(extension);
        }

        return filename;
    }

    /**
     * Rename folder with UUID
     *
     * @param path directory path
     * @return directory name extracted from database, or the original path unchanged if it
     * couldn't be resolved or renamed
     */
    private Path renamePhysicalDirectoryNamedWithUUID(@NotNull Path path) {
        try {
            DirectoryNodeDto dto = directoryLogicalService.findDirectoryById(path.getFileName().toString());

            if (dto != null) {
                Path newName = path.resolveSibling(dto.getName());

                // Update physical folder name
                Files.move(path, newName);

                return newName;
            }

            log.warn("No se encontró un directorio lógico con id '{}' (ruta física: '{}'). Se conserva el " +
                    "nombre físico actual; verifique que el directorio exista en el backend.",
                    path.getFileName(), path);

        } catch (IOException e) {
            log.error("No se pudo renombrar el directorio físico '{}' a su nombre lógico. Detalle: {}",
                    path, e.getMessage());
        }

        return path;
    }


    /**
     * Check for duplicated files in physical storage and return unique filename
     *
     * @param parentPath absolute parent directory path
     * @param filename   filename
     */
    public Path getPathNameIfDuplicatedFile(@NotNull Path parentPath, String filename, String normFileName) {
        File finalFileName = new File(
                Paths.get(parentPath.toString(), normFileName).toString());
        int prefix = 1;

        while (finalFileName.exists()) {
            finalFileName = new File(
                    Paths.get(parentPath.toString(), String.format("%03d-%s", prefix, normFileName)).toString());
            prefix++;
        }

        return finalFileName.toPath();
    }


    /**
     * Validate UUID
     *
     * @param name name
     * @return {@code true} if element name is a valid UUID, {@code false} otherwise
     */
    private static Boolean isValidUUID(String name) {
        try {
            // for validation only
            UUID.fromString(name);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        return true;
    }

}