# Actualizaciones propias del port

La app de distribución tiene el paquete `io.github.adrigm.indigo`. La primera beta se identifica como `0.1.0-beta.1`, con `versionCode` 2. La [configuración del proyecto](../project.json) registra la identidad, el canal y la huella pública del certificado. El canal distribuye la app, el runtime y los adaptadores incluidos en la APK. Cada usuario importa localmente su copia preparada de Añil. Esa preparación retira el actualizador del juego y Discord y conserva la instalación de origen. [Preparación e importación](M2-STATUS.md).

## Buscar e instalar

1. Guarda en Añil y cierra el motor. En el menú lateral del lanzador, abre **Buscar actualizaciones**.
2. El canal estable se usa por defecto. Marca **Incluir versiones preliminares** si quieres recibir betas en esa consulta. La app consulta las releases públicas del repositorio y ofrece el mayor `versionCode` compatible.
3. Al confirmar la descarga se verifica la APK, incluido su tamaño, SHA-256, ABI, SDK mínimo, paquete y `versionCode`. El certificado de firma efectiva de la APK debe coincidir con el de la app instalada.
4. Si Android lo pide, permite instalar desde Indigo Android y vuelve al lanzador. La instalación se confirma en el instalador del sistema. La app exige que el motor esté cerrado antes de entregarle la APK.
5. La nueva versión conserva la biblioteca importada, el guardado y las preferencias. Comprueba el resultado en el lanzador al volver a abrir la app.

Una consulta sin publicaciones compatibles o un fallo de red permiten seguir usando el juego. La app ofrece abrir la página oficial para la instalación manual. Los archivos temporales de descarga viven en caché privada. [GitHub Releases](https://github.com/adrigm/indigo-recomp/releases).

## Guardar y recuperar partidas

Con el juego cerrado, abre **Copias de partidas** en el menú lateral. Exporta el ZIP a una ubicación que puedas conservar y vuelve a importarlo desde ese mismo menú. La recuperación valida las entradas, tamaños y hashes antes de cambiar los slots. Una importación conserva una copia privada de los guardados previos, accesible desde **Recuperar copia anterior**. Mantén una copia externa para recuperar después de una desinstalación o cambiar de dispositivo.

Los ZIP de Windows creados por [anil-saves.ps1](../tools/anil-saves.ps1) usan el mismo formato. Restaura únicamente partidas propias o de un origen de confianza. Verificar el contenedor y la cabecera Marshal acredita su integridad de transporte. La carga efectiva depende de la compatibilidad con los datos del juego. La variante de diagnóstico tiene un paquete separado. Para pasar de ella a la beta, exporta la partida, importa la copia preparada en la beta y restaura el ZIP.

## Publicar una actualización

Mantén el certificado y el application ID. Sube `versionCode` para cada publicación, incluidas las betas. El empaquetado genera la APK ARM64 firmada, las fuentes correspondientes, los avisos, el informe de compilación depurado y `SHA256SUMS`. La release incluye `indigo-update.json` con `schemaVersion`, `applicationId`, `versionName`, `versionCode`, `releaseTag`, `channel`, `apkAssetName`, `abi`, `minSdk`, `sizeBytes`, `sha256`, `signingCertificateSha256` y `releaseNotesUrl`. La app resuelve los assets desde la release oficial. El manifiesto de actualización se genera de la APK firmada. [Compilación y publicación local](LOCAL-BUILDS.md).

Después de publicar, cualquier corrección requiere un tag y un código superiores. Si un usuario sale del canal preliminar y tiene una beta más nueva, debe esperar a una estable posterior. La descarga puede repetirse tras cancelar el instalador. Conserva una copia privada del almacén de firma. La credencial de Windows está cifrada para la cuenta que la creó. Para recuperar en otro PC, guarda el almacén y su contraseña recuperable por separado en un medio privado. [Firma de APK de Android](https://developer.android.com/tools/apksigner).
