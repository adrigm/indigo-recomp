# Arquitectura propuesta

Estado: diseño inicial, no implementación. Ver [evaluación del runtime](runtime-evaluation.md) y [auditoría del juego](game-audit.md) para los hechos observados.

## Componentes

| Capa | Responsabilidad |
| --- | --- |
| Host Android | Importación de la copia local, permisos, configuración, ciclo de vida y selección de displays |
| Motor nativo ARM64 | mkxp-z, SDL, Ruby y renderizado del juego original |
| Adaptador Ruby propio | Leer estado en momentos seguros y ejecutar comandos mediante las reglas de Añil |
| Puente JNI | Transportar snapshots y una cola acotada de solicitudes/respuestas |
| Estado del panel | Modelo inmutable/versionado compartido por las pantallas en el proceso del juego, separado de las Activities |
| Panel nativo Kotlin | Equipo, mapa, bolsa, combate y navegación táctil o por mando |

Hay una única instancia del motor y una única partida. Crear una segunda Activity no inicia otro juego. El candidato ejecuta el motor en el proceso `:game`; el panel y su almacén deben vivir en ese mismo proceso, o requerirían IPC explícito. El proceso de Android se puede terminar: ni un ViewModel ni un servicio sustituyen al guardado real del juego.

## Flujo de datos

1. El hilo del juego obtiene un snapshot de sus objetos Ruby.
2. El adaptador publica datos de presentación mediante la extensión `Android.bridge` existente en el candidato. El detalle del transporte de vuelta debe implementarse.
3. JNI entrega una copia a Android; la interfaz la procesa en su hilo principal.
4. Una pulsación del panel produce una solicitud tipada, con sesión, revisión y contexto.
5. El hilo Ruby consume la cola en un punto seguro, valida la solicitud y llama a las funciones del juego.
6. El motor confirma o rechaza la acción y publica el nuevo estado.

Android no accede a punteros Ruby ni modifica directamente equipo, inventario o variables. No se debe ejecutar Ruby desde el hilo de UI ni bloquear el renderizado esperando una respuesta Android.

## Pantallas y entrada

El panel de diagnóstico usa `Presentation` en un display elegible. El firmware de la Thor probado en M3 admitió una presentación táctil en la pantalla inferior. Si la presentación no está disponible, `CompanionActivity` usa `ActivityOptions.setLaunchDisplayId` después de comprobar la autorización de Android. La Activity comparte el proceso del juego y reutiliza su SDL para los eventos de mando que recibe. [Pruebas de M3](M3-STATUS.md).

El usuario puede asignar e intercambiar juego y panel desde el lanzador para el próximo arranque. Los displays se descubren en cada sesión. Si se pierde el display del panel, el menú del juego permite abrir la vista en la pantalla que sigue disponible.

Un enrutador de entrada definirá modo juego y modo panel. Los eventos recibidos por la Activity del panel se dirigirán al consumidor adecuado; al cambiar de modo se liberarán pulsaciones mantenidas. Probar el comportamiento de foco de la Thor es parte de M3.

## Datos y recursos

La app importará la carpeta del juego mediante Storage Access Framework y copiará el contenido a almacenamiento propio para ofrecer rutas normales a Ruby/SDL. La copia de origen seguirá intacta. El importador comprobará integridad, versión, espacio libre y rutas de archivo; los datos de partidas se almacenarán aparte para permitir actualizaciones.

Los adaptadores se cargarán desde un mecanismo de preload/patch validado para la versión elegida. El preload ocurre antes de definir las clases del juego: los hooks se instalarán en un punto posterior, tras las sobreescrituras de plugins, salvo ajustes que deban aplicarse antes de fijar rutas de guardado. No se da por hecho que editar `Data/Scripts/` altere los contenedores compilados que carga el runtime. Antes de parchear, registrar hashes locales y el orden efectivo de carga.

El panel obtendrá imágenes, nombres y reglas de la copia importada. Los prototipos públicos usarán contenido propio o ficticio. Ningún snapshot incluirá rutas personales ni objetos Ruby serializados completos.

## Actualizaciones propias

La copia de Añil es una entrada fija. El perfil Android retirará su actualizador y Discord antes del arranque; no se incluirán sus ejecutables, librerías ni callbacks activos. La instalación original privada permanecerá intacta.

El port tendrá identidad, versión y canal de releases propios definidos inicialmente en [project.json](../project.json). Las actualizaciones de APK y adaptadores se distribuirán juntas, con la misma identidad y firma y un `versionCode` creciente. El juego importado y las partidas se conservarán fuera de los archivos reemplazados por la actualización. La [política de actualizaciones](UPDATES.md) define los pasos; todavía no hay cliente Android ni publicación de APK implementados.

## Recuperación y rendimiento

Cada carga de partida o reinicio crea una nueva sesión del puente y cancela las solicitudes pendientes. Si el adaptador falla, el motor debe conservar sus menús originales y permitir desactivar el panel. Las funciones de consulta se incorporarán antes que las mutaciones.

Medir FPS, tiempos de frame, memoria y coste de snapshots con el mismo escenario y con el panel activado/desactivado. Publicar cambios relevantes y limitar la cadencia; evitar enviar todas las texturas y datos del mapa en cada frame. La frecuencia y presupuesto finales se decidirán con medidas en la Thor.

## Fuentes de las decisiones

- [ActivityOptions.setLaunchDisplayId](https://developer.android.com/reference/android/app/ActivityOptions#setLaunchDisplayId(int)) y [lanzamiento de Activities en varios displays](https://source.android.com/docs/core/display/multi_display/activity-launch).
- [Presentation](https://developer.android.com/reference/android/app/Presentation): restricciones y ciclo de vida.
- [Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider): selección de documentos por el usuario.
- [PokeDaisy, pantallas y dispositivos](https://pokedaisy.com/docs/devices/): referencia funcional del reparto juego/panel; no se ha integrado código suyo.
