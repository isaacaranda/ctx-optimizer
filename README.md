# ctx-optimizer

CLI multiplataforma en Java 21 que reduce el ruido de comandos, logs y diffs antes de enviarlos al contexto de un agente de IA.

Es determinista, no utiliza modelos externos y redacta secretos antes de mostrar o devolver contenido. Puede usarse manualmente o integrarse globalmente con Claude Code.

## Como funciona

### Uso manual

`ctx-optimizer` ejecuta un comando permitido o recibe texto, detecta su tipo y selecciona un optimizador especializado:

```text
Comando, archivo o stdin
          |
          v
Deteccion de tipo
          |
          v
Redaccion de secretos
          |
          v
Filtro especializado
          |
          v
Resumen compacto + metricas
```

Los tipos reconocidos son Git status, Git diff, Maven, logs, stacktraces Java y contenido generico.

Para `git-diff`, el modo equilibrado conserva nombres de archivo, conteos, cabeceras `@@` y fragmentos del inicio y final de cada hunk. Los hunks extensos se marcan con lineas omitidas, el detalle se limita por archivo y globalmente, y los cuerpos de lockfiles generados se omiten. Esto permite revisar la estructura y parte del codigo sin enviar el diff completo.

### Integracion con Claude Code

La instalacion global registra dos hooks para la herramienta `Bash`:

```text
Claude propone un comando Bash
          |
          v
PreToolUse -> permite, solicita confirmacion o bloquea
          |
          v
Claude Code ejecuta el comando
          |
          v
PostToolUse -> redacta y optimiza la salida
          |
          v
Claude recibe updatedToolOutput compacto
```

El JAR no permanece ejecutandose como servicio. Claude Code inicia un proceso Java para cada hook y el proceso termina despues de responder.

La integracion solo intercepta llamadas a `Bash`. El prompt del usuario y herramientas internas como `Read`, `Grep` y `Glob` no pasan por el optimizador.

## Requisitos

- Java 21 o superior.
- Maven 3.9 o superior solamente para compilar el proyecto.
- Claude Code para utilizar la integracion automatica.

Comprueba Java:

```bash
java -version
```

## Construccion

Desde la raiz del proyecto:

```bash
mvn clean package
```

El JAR universal queda disponible en:

```text
target/ctx-optimizer.jar
```

El mismo archivo funciona en Windows, Linux y macOS si Java 21 esta disponible.

## Instalacion global en Claude Code

Ejecuta el instalador desde cualquier ubicacion:

```bash
java -jar ctx-optimizer.jar install claude --global
```

Desde este repositorio en PowerShell:

```powershell
java -jar D:\workspace\ctx-optimizer\target\ctx-optimizer.jar install claude --global
```

El instalador realiza estas acciones:

1. Detecta Windows, Linux o macOS.
2. Copia el JAR a una ubicacion estable con el nombre `ctx-optimizer.jar`.
3. Lee `~/.claude/settings.json` sin eliminar opciones o hooks existentes.
4. Crea `~/.claude/settings.json.bak` antes de modificar la configuracion.
5. Registra los hooks globales `PreToolUse` y `PostToolUse` para `Bash`.
6. Elimina registros anteriores de ctx-optimizer para evitar duplicados.

Reinicia Claude Code despues de instalar. Dentro de Claude Code puedes ejecutar `/hooks` para revisar los hooks activos.

## Comprobar la instalacion

```bash
java -jar ctx-optimizer.jar doctor
```

Una instalacion correcta muestra:

```text
OK Java 21
OK Installed JAR: .../ctx-optimizer/ctx-optimizer.jar
OK Claude PreToolUse hook
OK Claude PostToolUse hook
```

`doctor` devuelve codigo `0` cuando todo esta correcto y codigo `1` si falta Java, el JAR instalado o alguno de los hooks.

## Uso manual

### Version y ayuda

```bash
java -jar ctx-optimizer.jar version
java -jar ctx-optimizer.jar --help
```

### Ejecutar un comando seguro

```bash
java -jar ctx-optimizer.jar run git status
java -jar ctx-optimizer.jar run git diff
java -jar ctx-optimizer.jar run mvn test
java -jar ctx-optimizer.jar run docker ps
```

`run` valida primero la politica de seguridad, ejecuta el comando y optimiza `stdout` y `stderr`.

### Optimizar un archivo

```bash
java -jar ctx-optimizer.jar file application.log
java -jar ctx-optimizer.jar file application.log --type logs
```

### Optimizar stdin

PowerShell:

```powershell
Get-Content application.log | java -jar ctx-optimizer.jar optimize --type logs
git diff | java -jar ctx-optimizer.jar optimize --type git-diff
```

Linux y macOS:

```bash
cat application.log | java -jar ctx-optimizer.jar optimize --type logs
git diff | java -jar ctx-optimizer.jar optimize --type git-diff
```

Si no proporcionas `--type`, la herramienta intenta detectarlo automaticamente.

### Formato JSON

```bash
java -jar ctx-optimizer.jar run git status --json
cat application.log | java -jar ctx-optimizer.jar optimize --json --type logs
```

El JSON incluye optimizador, estado, resumen, detalles, hallazgos, advertencias y metricas de reduccion. `optimizedLines` representa lineas de contenido semantico, no todas las lineas decorativas del renderer de texto.

### Salida original redactada

```bash
java -jar ctx-optimizer.jar run git status --raw
cat application.log | java -jar ctx-optimizer.jar optimize --raw
```

`--raw` conserva la salida original, pero sigue ocultando secretos detectados.

## Tipos disponibles

El parametro `--type` acepta:

- `git-status`
- `git-diff`
- `maven`
- `logs`
- `stacktrace`
- `generic`

## Politica de seguridad

Comandos permitidos inicialmente:

- `git status`, `git diff`, `git log`, `git show`
- `mvn test`, `mvn package`
- `gradle test`, `gradle build`
- `docker ps`, `docker logs`, `docker compose logs`
- `kubectl get`, `kubectl logs`, `kubectl describe`
- `ls`, `find`, `cat`, `rg`, `grep`

Comandos bloqueados:

- `rm`, `dd`, `mkfs`, `shutdown`, `reboot`
- `docker system prune`
- `kubectl delete`
- `drop database`, `truncate`
- descargas conectadas directamente a un shell

Los comandos desconocidos requieren confirmacion en Claude Code. En el comando manual `run`, no se ejecutan porque el MVP no implementa confirmacion interactiva.

La politica tambien inspecciona expresiones compuestas para impedir casos como:

```bash
git status && rm -rf target
```

## Redaccion de secretos

Antes de optimizar, la herramienta intenta ocultar:

- passwords, tokens y API keys.
- encabezados Bearer y cookies.
- credenciales incluidas en URLs JDBC.
- tokens GitHub y access keys de AWS.
- claves privadas PEM.

La redaccion reduce el riesgo de enviar secretos al modelo, pero no reemplaza un gestor de secretos ni controles de seguridad del sistema.

## Actualizacion

Descarga o construye una version nueva y ejecuta nuevamente:

```bash
java -jar ctx-optimizer-nuevo.jar install claude --global
```

El instalador reemplaza el JAR administrado y actualiza sus hooks sin duplicarlos.

## Desinstalacion

Utiliza preferentemente el JAR descargado o construido:

```bash
java -jar ctx-optimizer.jar uninstall claude --global
```

La desinstalacion elimina solamente:

- Los handlers de hooks administrados por ctx-optimizer.
- El JAR copiado a la carpeta de datos de la aplicacion.

Las demas opciones y hooks de Claude Code se conservan. En Windows, si ejecutas la desinstalacion desde el propio JAR instalado, su borrado se programa para despues de finalizar la JVM.

## Ubicaciones instaladas

| Sistema | JAR administrado |
|---|---|
| Windows | `%LOCALAPPDATA%\ctx-optimizer\ctx-optimizer.jar` |
| Linux | `${XDG_DATA_HOME:-~/.local/share}/ctx-optimizer/ctx-optimizer.jar` |
| macOS | `~/Library/Application Support/ctx-optimizer/ctx-optimizer.jar` |

Claude Code utiliza en los tres sistemas:

```text
~/.claude/settings.json
~/.claude/settings.json.bak
```

## Solucion de problemas

### `doctor` indica que falta Java

Instala Java 21 o superior y comprueba que `java` este disponible en `PATH`.

### Claude no utiliza los hooks

1. Ejecuta `doctor`.
2. Reinicia completamente Claude Code.
3. Revisa `/hooks` dentro de Claude Code.
4. Comprueba que el hook tenga matcher `Bash`.

### Un comando no se optimiza

Solo las llamadas a `Bash` son automaticas. `Read`, `Grep`, `Glob` y el prompt del usuario no atraviesan estos hooks.

### Recuperar la configuracion anterior

Revisa el respaldo antes de reemplazar manualmente la configuracion:

```text
~/.claude/settings.json.bak
```

## Desarrollo y pruebas

Suite completa:

```bash
mvn test
```

Build limpio con pruebas y JAR ejecutable:

```bash
mvn clean package
```

La suite cubre modelo, redaccion, politica de comandos, optimizadores, protocolo de hooks, CLI, rutas de Windows/Linux/macOS e instalacion global idempotente.
