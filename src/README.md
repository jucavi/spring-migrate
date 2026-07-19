# spring-migrate

## ¿Qué hace esta herramienta?

Es una aplicación de línea de comandos (Spring Boot) que migra un árbol de archivos y carpetas
**físico** (disco) a la estructura **lógica** gestionada por una API REST externa (un backend
documental/DMS). No es un servidor web: arranca, ejecuta la migración vía `CommandLineRunner` y
termina.

En cada ejecución:

1. **Normaliza nombres de directorios compuestos**: si un directorio lógico tiene un nombre con
   "/" (p. ej. `"a/b/c"`), lo descompone creando la jerarquía de directorios padre e intenta
   fusionarlo con un directorio ya existente del mismo nombre/padre (reasignando sus hijos).
2. **Recorre el árbol físico** a partir de la ruta indicada:
    - Para cada **archivo** cuyo nombre físico sea un **UUID válido**, busca el registro lógico
      correspondiente en la API, resuelve su extensión real a partir del mimeType (catálogo de
      tipos de archivo), evita colisiones de nombre (prefijos `001-`, `002-`, ...), actualiza el
      registro remoto y finalmente renombra/mueve el archivo físico para que coincida.
    - Para cada **directorio** cuyo nombre físico sea un UUID válido, lo renombra en disco al
      nombre lógico correspondiente y sigue recorriendo dentro de él.
    - Los archivos cuyo nombre físico no sea un UUID se registran como error y se omiten (crear
      registros lógicos nuevos para ellos no está soportado actualmente).

## Entorno necesario

- **JDK 17+** para compilar y ejecutar (`pom.xml` declara `<java.version>17</java.version>`,
  el mínimo real que exige Spring Boot 3.1). Cualquier JDK 17 o superior sirve, incluyendo
  versiones recientes (23+): el proyecto fija explícitamente Lombok `1.18.46` (ver
  `<lombok.version>` en `pom.xml`) y declara `lombok` como `annotationProcessorPath` del
  `maven-compiler-plugin`, así que no depende de qué JDK tengas instalado por defecto.
- Usa **`./mvnw`** (wrapper incluido en el repo, descarga Maven 3.9.9 automáticamente la primera
  vez) en vez de un Maven instalado a mano, para evitar divergencias de versión entre máquinas.
- Acceso de red a la API backend (documental/DMS) contra la que se va a migrar.

## Compilar y ejecutar

```bash
./mvnw clean package -DskipTests
java -jar target/spring-migrate-0.0.1-SNAPSHOT.jar <ruta_directorio_a_migrar> [url_api]
```

- Sin argumentos: solo imprime el mensaje de uso, no toca nada.
- Antes de migrar, pide confirmación interactiva (`S/n`) por stdin, porque la operación puede
  dañar la base de datos y el sistema de archivos si algo sale mal. Para automatizarla hay que
  encauzar la respuesta por stdin (`printf 's\n' | java -jar ...`), asumiendo el riesgo.

## Configuración según entorno

La URL de la API se resuelve en `CustomAppConfiguration`, con esta precedencia (de mayor a menor):

1. **Segundo argumento del jar**, si se pasa:
   ```bash
   java -jar migrate.jar <ruta_directorio> http://mi-backend.entorno:9004
   ```
2. **`app.api-url`** en `application.properties` (o cualquier override estándar de Spring:
   `-Dapp.api-url=...`, variable de entorno `APP_API_URL`, un
   `application-<perfil>.properties`, etc.).
3. Si ninguna de las dos está presente, el valor por defecto `http://localhost:9004`.

`app.root-folder` de `application.properties` sigue siendo configuración **muerta**: `App.java`
toma la ruta a migrar directamente del primer argumento del CLI (`args[0]`), no de esa propiedad.

## Advertencias operativas

- **Haz backup de la base de datos y del sistema de archivos antes de ejecutar.** La migración
  mueve/renombra archivos físicos y actualiza/borra registros remotos; no es idempotente ni
  reversible automáticamente si se interrumpe a mitad de camino.
- El catálogo de tipos de archivo (mimeType → extensión) se carga de forma **perezosa** desde la
  API: no se pide al arrancar, sino la primera vez que se necesita para resolver la extensión de
  un archivo. Esto permite ver el mensaje de uso aunque el backend esté caído, pero si el backend
  cae durante la migración (o el catálogo llega vacío), los archivos restantes se procesan sin
  poder resolver su extensión hasta reiniciar el proceso — revisa los logs de nivel `ERROR`/`WARN`
  para detectarlo.
- Los errores de datos inconsistentes entre el sistema de archivos y el backend (UUID sin
  registro remoto, directorio padre inexistente, etc.) se registran con un mensaje descriptivo y
  se omiten uno a uno; no abortan el resto de la migración.

## Tests

```bash
./mvnw test
```

La mayoría de los tests son `@SpringBootTest` de integración que requieren el backend real
corriendo en la URL configurada (por defecto `http://localhost:9004`); sin él, fallan con
`ConnectException` — eso indica falta de backend, no un fallo del código.

---

## Histórico: parches aplicados al proyecto backend durante la integración

Lo siguiente **no es código de este repositorio**: son notas de cambios ad-hoc aplicados
manualmente sobre el proyecto **backend** (API documental) durante pruebas de integración con esta
herramienta de migración. Se conservan aquí como referencia si hay que depurar inconsistencias del
lado de la API.

## filter-local-properties
```editorconfig
filter.rootPath=c:/
```

## FileController#updateFile
- Descomentado endpoint update
- modificado #isvalid()
```java
dto.isValid(false, true);
```
- Añadimos 
```java
parentDirectory = (Directory) Hibernate.unproxy(parentDirectory);
fileType = (FileType) Hibernate.unproxy(fileType);
```
-Se agrega try-catch
* linea 622
```java
// Added try catch for debug
try {
    // only move physical
    entity = fileService.updateFile(FileDto.convertToEntity(dto, parentDirectory,
            fileType));
} catch (Exception ex) {
    // Set entity null
    entity = null;
}
```

## FileServiceImpl#updateFile
* linea 90
```java
} else {

    // moveFile(getFilePathBase(oldFile), getFilePathBase(updatedFile), oldFile.getName(), updatedFile.getName());

}
```


## DirectoryController#getAll
- Sustituimos por error 500
```java
// COMENTTADO POR ERROR 500: NuSuchElementException
//		List<DirectoryDto> dtos = entities.stream().map(directory -> {
//			DirectoryDto dto = DirectoryDto.convertToDto(directory);
//			dto.setPathBase(directoryService.getDirectoryPathBase(directory));
//			return dto;
//		}).collect(Collectors.toList());
```
a
```java
List<DirectoryDto> dtos = new ArrayList<>();
for (Directory directory : entities) {
    try {
       DirectoryDto dto = DirectoryDto.convertToDto(directory);
       String d = directoryService.getDirectoryPathBase(directory);
       dto.setPathBase(d);
       dtos.add(dto);
    } catch (Exception ex) {
       System.out.println(ex.getMessage());
    }
}
 
Hibernate.unproxy(dtos);
```

* Un borrado con purga borra el directorio físico, así que comentamos la linea 391
```java
// deletePhisicalDirectory(directory);
```

## DirectoryServiceImp#updateDirectory
- Se comenta porque fisicamente no existen los directorios
  1. Si los directorios existen se puede dejar comentado
```java
		// Se mueve el directorio
		if (Boolean.parseBoolean(env.getProperty(PROPERTY_UUID_REPRESENTATION))) {

//			moveDirectory(getDirectoryPathBase(oldDirectory), getDirectoryPathBase(updatedDirectory),
//					oldDirectory.getId().toString(), updatedDirectory.getId().toString());

		} else {

//			moveDirectory(getDirectoryPathBase(oldDirectory), getDirectoryPathBase(updatedDirectory),
//					oldDirectory.getName(), updatedDirectory.getName());
```