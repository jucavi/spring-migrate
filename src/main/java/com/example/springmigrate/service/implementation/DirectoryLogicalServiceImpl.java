package com.example.springmigrate.service.implementation;

import com.example.springmigrate.dto.ContentDirectoryNodeDto;
import com.example.springmigrate.dto.DirectoryFilterNodeDto;
import com.example.springmigrate.dto.DirectoryNodeDto;
import com.example.springmigrate.repository.IDirectoryRepository;
import com.example.springmigrate.service.IDirectoryLogicalService;
import lombok.AllArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

@Service
@Log4j2
@AllArgsConstructor
public class DirectoryLogicalServiceImpl implements IDirectoryLogicalService {

    private final IDirectoryRepository repository;

    /**
     * Returns a list af leafs created. A failure normalizing one directory is logged and skipped
     * so it doesn't abort normalization of the rest.
     *
     * @return list of leafs created
     */
    @Override
    public List<DirectoryNodeDto> normalizeDirectoriesNames() {

        List<DirectoryNodeDto> leafs = new ArrayList<>();
        List<DirectoryNodeDto> directories;

        try {
            directories = repository.findAll();
        } catch (IOException e) {
            log.error("No se pudo obtener el listado de directorios desde la API para normalizar sus " +
                    "nombres. Verifique la conectividad con el backend configurado. Detalle: {}", e.getMessage());
            return leafs;
        }

        if (directories == null) {
            log.error("La API devolvió una respuesta no exitosa al solicitar el listado de directorios " +
                    "(GET /directories). Se omite la normalización de nombres compuestos.");
            return leafs;
        }

        for (DirectoryNodeDto directory : directories) {

            String name = directory.getName();
            Path namePath = Paths.get(name);

            // paths with name count > 1, means complex directory names
            if (namePath.getNameCount() > 1) {
                try {
                    // Do the magic here
                    // split directory name and create simple directories
                    leafs.add(createParentsAndRenameLeaf(directory));
                } catch (IOException e) {
                    log.error("No se pudo normalizar el directorio '{}' (id={}) con nombre compuesto. " +
                            "Se omite y se continúa con el resto. Detalle: {}",
                            name, directory.getId(), e.getMessage());
                } catch (NullPointerException e) {
                    log.error("El directorio '{}' (id={}) parece tener datos inconsistentes en el backend " +
                            "(por ejemplo, un parentDirectoryId que ya no existe). Se omite su " +
                            "normalización; revise el registro remoto antes de reintentar. Detalle: {}",
                            name, directory.getId(), e.getMessage(), e);
                }
            }
        }

        // Must return a list of leafs directories nodes renamed
        return leafs;
    }


    /**
     * Creates directory
     *
     * @param name directory name
     * @param pathBase absolute parent path
     * @return directory created
     */
    public DirectoryNodeDto createDirectory(String name, String pathBase) throws IOException {

        List<DirectoryNodeDto> request = new ArrayList<>();
        request.add(DirectoryNodeDto.builder()
                .active(true)
                .name(name)
                .pathBase(pathBase)
                .build());

        // Creates directories, null if an error occurred or directory already exists
        DirectoryNodeDto result = createDirectories(request);

        if (result == null) {
            result = findDirectoryByBasePath(name, pathBase);
        }

        return result;
    }


    /**
     * Creates a directory under a known logical parent, or returns the existing one if it
     * already exists. Unlike {@link #createDirectory(String, String)}, resolution of an
     * already-existing directory is done by {@code parentId} instead of comparing {@code pathBase}
     * strings, so it keeps working after an ancestor directory has been renamed on disk (renaming
     * a directory does not update the stored {@code pathBase} of its descendants).
     *
     * @param name directory name
     * @param parentId logical id of the parent directory
     * @param pathBase absolute physical path of the parent, required by the API to create new directories
     * @return directory created or found, otherwise {@code null}
     */
    @Override
    public DirectoryNodeDto createDirectory(String name, String parentId, String pathBase) throws IOException {

        List<DirectoryNodeDto> request = new ArrayList<>();
        request.add(DirectoryNodeDto.builder()
                .active(true)
                .name(name)
                .pathBase(pathBase)
                .build());

        // Creates directories, null if an error occurred or directory already exists
        DirectoryNodeDto result = createDirectories(request);

        if (result == null) {
            result = findDirectoryByParentId(name, parentId);
        }

        return result;
    }


    /**
     * Find directory by identifier
     *
     * @param id identifier
     * @return directory if exists, otherwise {@code null}
     * @throws IOException if I/O error occurred
     */
    @Override
    public DirectoryNodeDto findDirectoryById(String id) throws IOException {
        return repository.findDirectoryById(id);
    }


    /**
     * Find directory by name and parent ID
     *
     * @param name directory name
     * @param parentId parent identifier
     * @return directory if exists, otherwise {@code null}
     * @throws IOException if I/O error occurred
     */
    @Override
    public DirectoryNodeDto findDirectoryByParentId(String name, String parentId) throws IOException {

        ContentDirectoryNodeDto content = new ContentDirectoryNodeDto();
        content.setActive(true);
        content.setExactName(name);
        content.setParentDirectoryId(parentId);

        DirectoryFilterNodeDto filter = new DirectoryFilterNodeDto();
        filter.setContent(content);
        filter.setPage(0);
        filter.setSize(Integer.MAX_VALUE);

        return repository.findDirectoryByFilter(filter);
    }


    /**
     * Find directory by name and base path
     *
     * @param name directory name
     * @param basePath base path
     * @return directory if exists, otherwise {@code null}
     * @throws IOException if I/O error occurred
     */
    @Override
    public DirectoryNodeDto findDirectoryByBasePath(String name, String basePath) throws IOException {

        // create a filter
        ContentDirectoryNodeDto content = new ContentDirectoryNodeDto();
        content.setActive(true);
        content.setExactName(name);

        DirectoryFilterNodeDto filter = new DirectoryFilterNodeDto();
        filter.setContent(content);
        filter.setPage(0);
        filter.setSize(Integer.MAX_VALUE);

        // find directory node
        List<DirectoryNodeDto> results = repository.findAllDirectoriesByFilter(filter);

        if (results == null) {
            log.warn("La búsqueda de directorios por nombre '{}' no devolvió resultados válidos (posible " +
                    "error HTTP no controlado en el backend).", name);
            return null;
        }

        for (DirectoryNodeDto dto : results) {
            // basePath.equalsIgnoreCase(...) evita un NPE cuando dto.getPathBase() es null, algo
            // válido para directorios "hoja" (ver #updateDirectory).
            if (basePath.equalsIgnoreCase(dto.getPathBase())) {
                return dto;
            }
        }

        return null;
    }


    /**
     * Create directory
     *
     * @param directories directory node with id null
     * @return list of directories created, otherwise {@code null}
     */
    @Override
    public DirectoryNodeDto createDirectories(List<DirectoryNodeDto> directories) throws IOException {
        List<DirectoryNodeDto> result = repository.createDirectory(directories);

        if (result == null || result.isEmpty()) {
            return null;
        }

        return result.get(result.size() - 1);
    }

    /**
     * Update a directory
     *
     * <ul>
     *     <li>If directory is leaf, pathBase must be {@code null}</li>
     *     <li>If directory is node, parentDirectoryId must be {@code null}</li>
     * </ul>
     *
     * @param directory directory
     * @return directory if updated, otherwise {@code null}
     */
    @Override
    public DirectoryNodeDto updateDirectory(DirectoryNodeDto directory) throws IOException {
        return repository.updateDirectory(directory);
    }


    /**
     * Creates all parents, delete duplicated leaf node, and rename original node as leaf keeping all children references
     *
     * @param directory complex named directory
     * @return leaf node with all children attached, or the directory unchanged if the operation
     * could not be completed (see logs)
     * @throws IOException if I/O error occurred
     */
    private DirectoryNodeDto createParentsAndRenameLeaf(DirectoryNodeDto directory) throws IOException {

        Path namePath = Paths.get(directory.getName());

        if (directory.getParentDirectoryId() == null) {
            log.error("El directorio '{}' (id={}) tiene nombre compuesto pero no tiene parentDirectoryId " +
                    "asignado en el backend. No es posible normalizar su nombre; revise la integridad de los " +
                    "datos remotos.", directory.getName(), directory.getId());
            return directory;
        }

        // create a parent
        DirectoryNodeDto rootParent = repository.findDirectoryById(directory.getParentDirectoryId());

        if (rootParent == null) {
            log.error("El directorio '{}' (id={}) referencia un directorio padre (parentDirectoryId={}) " +
                    "que no existe en el backend. No es posible normalizar su nombre; revise la integridad " +
                    "de los datos remotos.", directory.getName(), directory.getId(), directory.getParentDirectoryId());
            return directory;
        }

        // call with parent directory and only parents names
        DirectoryNodeDto lastParent = createFromRelativeRoute(rootParent, namePath.getParent(), 0);

        if (lastParent == null) {
            log.error("No fue posible crear o resolver la jerarquía de directorios padre para '{}' (id={}). " +
                    "Se omite su normalización.", directory.getName(), directory.getId());
            return directory;
        }

        String leafName = Paths.get(directory.getName())
                .getFileName()
                .toString();

        DirectoryNodeDto duplicatedDirectory = findDirectoryByParentId(leafName, lastParent.getId());

        if (duplicatedDirectory != null) {
            List<DirectoryNodeDto> children = findChildrenDirectories(duplicatedDirectory.getId());

            for (DirectoryNodeDto child : children) {
                child.setParentDirectoryId(directory.getId());
                child.setPathBase(null);
                // update logical directory
                repository.updateDirectory(child);
            }

            repository.deleteDirectoryHard(duplicatedDirectory.getId());
        }

        // Leaf update
        directory.setName(
                leafName);
        directory.setParentDirectoryId(lastParent.getId());
        directory.setPathBase(null);

        return repository.updateDirectory(directory);
    }


    /**
     * Returns a list of all children directories. Never returns {@code null}: an empty list is
     * returned (and a warning logged) if the backend response could not be used.
     *
     * @param parentId parent identifier
     * @return children directories
     * @throws IOException if I/O error occurred
     */
    public List<DirectoryNodeDto> findChildrenDirectories(String parentId) throws IOException {

        ContentDirectoryNodeDto content = new ContentDirectoryNodeDto();
        content.setActive(true);
        content.setParentDirectoryId(parentId);

        DirectoryFilterNodeDto filter = new DirectoryFilterNodeDto();
        filter.setContent(content);
        filter.setPage(0);
        filter.setSize(Integer.MAX_VALUE);

        List<DirectoryNodeDto> children = repository.findAllDirectoriesByFilter(filter);

        if (children == null) {
            log.warn("No se pudo obtener el listado de subdirectorios del directorio con id '{}'. Se " +
                    "asumirá que no tiene hijos.", parentId);
            return new ArrayList<>();
        }

        return children;
    }


    /**
     * Creates all directories from relative path in parent directory
     *
     * @param parent parent directory
     * @param path relative path
     * @param index index of subpath
     * @return last directory created, or {@code null} if creation could not be completed (see logs)
     * @throws IOException if I/O error
     */
    private DirectoryNodeDto createFromRelativeRoute(DirectoryNodeDto parent, Path path, Integer index) throws IOException {

        String actualDirectoryName = path.subpath(index, index + 1).toString();
        String pathBase = Paths.get(parent.getPathBase(), parent.getName()).toString();
        DirectoryNodeDto result = createDirectory(parent, actualDirectoryName, pathBase);

        if (result == null) {
            log.error("No se pudo crear ni encontrar el directorio '{}' dentro de '{}'. Se interrumpe la " +
                    "creación de la jerarquía de directorios padre en este punto.", actualDirectoryName, pathBase);
            return null;
        }

        if (index == path.getNameCount() - 1) {
            return result;
        }

        return createFromRelativeRoute(result, path, ++index);
    }

    /**
     * Creates directory
     *
     * @param parent candidate parent directory
     * @param name directory name
     * @param pathBase absolute parent path
     * @return directory created
     * @throws IOException if I/O error
     */
    private DirectoryNodeDto createDirectory(DirectoryNodeDto parent, String name, String pathBase) throws IOException {

        List<DirectoryNodeDto> request = new ArrayList<>();
        request.add(DirectoryNodeDto.builder()
                .active(true)
                .name(name)
                .pathBase(pathBase)
                .build());

        DirectoryNodeDto result = createDirectories(request);

        if (result == null) {
            // find directory node
            result = findDirectoryByParentId(name, parent.getId());
        }

        return result;
    }

}