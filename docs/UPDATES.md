# Actualizaciones propias del port

Estado: diseño y configuración inicial, 7 de diciembre de 2026. **No existe todavía una APK del port ni un cliente de actualización.** `project.json` registra decisiones para la implementación futura; ninguna aplicación consume actualmente este archivo. Las comprobaciones y descargas están deshabilitadas con `updates.enabled = false`.

## Alcance decidido

El port mantendrá fija la copia del juego importada por el usuario. Se retirarán por completo del port el actualizador original de escritorio, su comprobación forzada de versión, sus llamadas de arranque, las rutas de descarga y la ejecución de `poke_updater.exe`. También se retirarán Discord RPC, sus callbacks, carga de librerías y dependencias. Se trata de retirar estas funciones en la copia de trabajo y en la ruta de importación del port; la instalación original del usuario permanece intacta. Esta retirada aún debe implementarse y verificarse.

Las únicas actualizaciones distribuidas por este proyecto serán las de nuestra aplicación: runtime Android, adaptadores propios, interfaz de dos pantallas y correcciones del port. No descargarán gráficos, música, datos, scripts originales ni versiones nuevas del juego. Tampoco se iniciará un proceso de actualización upstream de mkxp-z: sus cambios se revisarán e integrarán en una nueva versión de nuestra APK.

Antes de arrancar la copia importada se deberá verificar que ningún bundle ejecutable conserve los puntos de entrada del actualizador o Discord. El inventario actual permite identificar esas integraciones, pero editar sus fuentes sueltas no garantiza que cambien los bundles cargados; la retirada deberá aplicarse a la preparación efectiva del juego descrita en la [auditoría](game-audit.md).

## Identidad y versiones

| Dato inicial | Valor preparado |
| --- | --- |
| Application ID propuesto | `io.github.adrigm.indigo` |
| Versión de desarrollo | `0.1.0-dev` |
| `versionCode` inicial | `1` |
| ABI inicial | `arm64-v8a` |
| Distribución propia | [GitHub Releases de adrigm/indigo-recomp](https://github.com/adrigm/indigo-recomp/releases) |
| Canal por defecto | Estable; acceso a versiones preliminares desactivado |
| Actualizador | Deshabilitado y sin implementar |

Estas versiones pertenecen al port y son independientes de las constantes de versión del juego. Cada APK publicada con esta identidad tendrá un `versionCode` entero mayor que todas las anteriores, incluyendo versiones preliminares. `versionName` sirve como etiqueta para el usuario; la comparación de actualizaciones utilizará `versionCode`. Android utiliza ese código para ordenar versiones y restringir retrocesos. [Documentación Android de versionado](https://developer.android.com/studio/publish/versioning).

Las builds personales de depuración usarán un ID separado, por ejemplo `io.github.adrigm.indigo.debug`, con el actualizador desactivado. No podrán reemplazar accidentalmente una instalación distribuida. La identidad de producción se fijará antes de la primera APK pública y después se mantendrá estable.

## Firma y publicación

Se generará una clave de firma propia y estable antes de la primera distribución. Su almacén y contraseñas quedarán fuera del repositorio y tendrán copia de recuperación privada. No se usará la clave debug pública de upstream para distribuir el port. La huella SHA-256 del certificado de producción se publicará al existir la clave; ahora figura `null` en `project.json` porque todavía no se ha creado ni verificado.

Cada actualización conservará el mismo application ID y certificado de firma. La política inicial no admite rotación de claves; si se necesita en el futuro, requerirá un diseño y pruebas específicos. Android exige APK firmadas y comprueba la identidad de firma al actualizar una aplicación. [Documentación Android de firma](https://developer.android.com/studio/publish/app-signing).

La primera publicación real incluirá:

- APK ARM64 firmada, por ejemplo `indigo-0.1.0-arm64-v8a.apk`.
- `indigo-update.json`, con contrato versionado y datos reales del artefacto.
- Lista SHA-256 de los artefactos, notas de cambios, compatibilidad del juego y límites conocidos.
- Fuente correspondiente del runtime y del port, versiones de dependencias e instrucciones reproducibles.

Una vez publicados, los artefactos de una versión no se sustituirán silenciosamente. Una corrección generará otra versión y otro `versionCode`. No se creará ahora una release, APK ficticia, checksum inventado o workflow que pretenda compilar una aplicación inexistente.

La compilación, firma y validación de cambios y PR se harán en este PC, utilizando un entorno Linux local si lo requiere el runtime. GitHub se empleará para el repositorio y para alojar releases; no se usarán GitHub Actions ni minutos de compilación o validación en CI. `project.json` registra `build.provider = local` y `githubActionsEnabled = false`.

Cuando exista la cadena de build, se compilará y probará localmente el commit de la entrega; después se creará la release y se subirán los artefactos ya terminados con herramientas como `gh release create` y `gh release upload`. La subida no compilará nada ni disparará un workflow. La release identificará el commit exacto y los hashes del runtime y dependencias. El archivo de código fuente automático de GitHub corresponde al commit del repositorio, pero no sustituye al código de las dependencias externas: también se aportará el conjunto de fuentes correspondiente a lo realmente incluido en la APK.

## Metadatos de una release futura

El asset `indigo-update.json` describirá una única APK ARM64. Este es el contrato propuesto; no se publica todavía un manifiesto de actualización operativo:

| Campo | Validación prevista |
| --- | --- |
| `schemaVersion` | Versión del contrato admitida por el cliente |
| `applicationId` | Coincide con la instalación de producción |
| `versionName`, `versionCode` | Nombre mostrado y código entero extraído también de la APK |
| `releaseTag`, `channel` | Corresponden a la release consultada y a estable/preliminar |
| `apkAssetName` | Nombre exacto del asset APK de esa release |
| `abi`, `minSdk` | Compatibles con el dispositivo; obtenidos de la build |
| `sizeBytes`, `sha256` | Tamaño y SHA-256 calculados después de firmar la APK definitiva |
| `signingCertificateSha256` | Huella del certificado real de la APK |
| `releaseNotesUrl` | Página HTTPS de esa release en el repositorio del proyecto |

La URL de descarga se tomará del asset de esa release en GitHub; el manifiesto no podrá dirigir a otro proveedor ni activar descargas del juego. El cliente limitará tamaños, tiempos y redirecciones de acuerdo con los hosts de descarga utilizados por GitHub. Una versión desconocida del contrato provocará un mensaje recuperable y permitirá abrir la página de releases.

La huella declarada en un manifiesto descargado no se considerará por sí sola prueba de confianza. Se comprobarán la firma criptográfica de la APK y el certificado esperado de la instalación actual; el instalador Android será la comprobación final. SHA-256 detecta que el archivo coincide con el artefacto anunciado, pero no sustituye la firma de la aplicación.

## Canales y búsqueda de versiones

El cliente consultará únicamente las releases públicas de `adrigm/indigo-recomp`, sin credenciales GitHub en la app. La [API de releases](https://docs.github.com/en/rest/releases/releases#list-releases) expone las publicaciones y sus assets; los tags sin release no se tratarán como versiones instalables.

El canal estable omitirá drafts y releases marcadas como `prerelease`. El canal preliminar será una elección explícita del usuario y admitirá ambas clases de publicaciones. Se recorrerán las páginas necesarias para encontrar releases compatibles; la selección se hará por el mayor `versionCode` válido del canal, no por el orden de nombres de tags ni únicamente por la fecha de publicación. Una release sin APK o metadatos completos se descartará.

Volver de preliminares a estable cambiará qué versiones se ofrecen, pero no instalará una versión con código inferior. Si la estable disponible es más antigua, se esperará a una estable posterior. El cliente tratará una respuesta sin releases como «todavía no hay versiones» y un fallo de red como un error de consulta; ninguno impedirá jugar.

La primera ruta de uso será manual: «Buscar actualizaciones» abre una consulta y muestra versión, cambios y tamaño. Después podrá añadirse una comprobación periódica opcional para avisar, siempre con descarga confirmada. La configuración actual no activa ni programa consultas de red.

## Descarga e instalación con intervención del usuario

1. Consultar releases, filtrar canal y compatibilidad y mostrar la versión candidata con sus cambios.
2. Tras pulsar «Descargar», guardar la APK en una carpeta temporal privada, comprobar espacio libre, tamaño máximo, SHA-256 y metadatos reales del paquete.
3. Verificar application ID, `versionCode` superior, ABI/API y firma del certificado esperado. Borrar o aislar una descarga incompleta; no ofrecerla para instalar.
4. Antes de continuar, solicitar guardar mediante el mecanismo del juego en un punto seguro y cerrar la sesión activa. Si no puede guardarse, mantener la descarga para más tarde. No actualizar durante un turno o evento.
5. Tras pulsar «Instalar», comprobar si Android permite solicitar instalaciones desde esta app. Si hace falta habilitar esa fuente, abrir el ajuste del sistema y volver a comprobarlo al regresar. La [API `canRequestPackageInstalls`](https://developer.android.com/reference/android/content/pm/PackageManager#canRequestPackageInstalls()) documenta esa autorización.
6. Entregar la APK al instalador del sistema mediante una URI `content://` con permiso temporal de lectura. El usuario confirma o cancela en Android. No habrá instalación silenciosa, desinstalación previa ni borrado de datos.
7. En el siguiente arranque, consultar la versión realmente instalada para confirmar el resultado; mostrar «descargada» no equivale a «instalada». Limpiar la caché temporal solo tras completar o cancelar el flujo de forma recuperable.

Si el mecanismo de instalación desde la app no está disponible, se ofrecerá abrir la release para descargar e instalar manualmente. No se requerirá root. La implementación concreta de verificación APK, permisos e integración con el instalador queda pendiente junto con el resto del cliente.

## Conservación de la copia del juego y de las partidas

La distribución separará tres áreas persistentes: copia del juego importado, partidas y configuración propia. Los APK y metadatos descargados vivirán en caché, fuera de esas áreas. Las rutas definitivas se fijarán al implementar el importador; actualmente no existen como estructura de una app instalada.

Actualizar la APK conservará el application ID y los datos de aplicación. El proceso de actualización no sustituirá la copia importada ni descargará una nueva. Los adaptadores propios se versionarán aparte y se aplicarán sobre una copia de trabajo controlada, conservando el material importado para reconstruirla. Una nueva versión del adaptador no deberá interpretarse como una nueva versión del juego.

Antes de una migración de partidas o configuración se guardará una copia privada y se registrará la versión del formato. Se preferirán cambios atómicos y recuperables; un fallo no debe destruir el último guardado correcto. El formato original de guardado se conservará cuando sea posible. Cualquier divergencia necesaria se documentará y comprobará antes de distribuirla.

La instalación de una APK antigua no es una estrategia automática de recuperación: puede quedar bloqueada por Android o no entender un formato nuevo. La recuperación inicial consistirá en conservar copias exportables y publicar una versión corregida con código mayor. La desinstalación y la limpieza de datos quedan fuera del flujo de actualización.

## Pruebas necesarias antes de habilitarlo

- Confirmar que ni una importación nueva ni un guardado existente ejecutan actualizador original o Discord, también sin conexión y al arrancar los plugins efectivos.
- Instalar dos APK propias firmadas con el mismo certificado y códigos crecientes, comprobando conservación del juego, partidas, controles y asignación de pantallas.
- Rechazar checksum incorrecto, firma distinta, paquete equivocado, código antiguo, API/ABI incompatibles y manifiesto desconocido.
- Comprobar canal estable y preliminar, tags sin release, ausencia de publicaciones, rate limit, pérdida de red, poco espacio y descarga interrumpida.
- Cancelar tanto el permiso de fuente externa como el instalador; reanudar después sin perder el guardado ni bloquear el juego.
- Simular fallo de migración y verificar recuperación a partir de la copia previa.

Solo después de tener APK reales, firma definitiva y estas pruebas se conectará la configuración con el cliente y se habilitarán las consultas. Lo preparado en esta entrega es el contrato y la ruta de trabajo; la eliminación funcional de integraciones y el actualizador propio continúan pendientes de implementación.
