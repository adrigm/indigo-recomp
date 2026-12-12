# Actualizaciones propias del port

La app de distribución tiene el paquete `io.github.adrigm.indigo`. La versión actual es `0.4.0-beta.1`, con `versionCode` 6; antes fueron `0.3.0-beta.1` (`versionCode` 5), `0.2.0-beta.2` (`versionCode` 4), `0.2.0-beta.1` (`versionCode` 3) y la primera beta, `0.1.0-beta.1` (`versionCode` 2). La [configuración del proyecto](../project.json) registra la identidad, el canal y la huella pública del certificado. El canal distribuye la app, el runtime y los adaptadores incluidos en la APK. Cada usuario importa su copia de Añil (la española v4.14 o la traducción inglesa Pokémon Indigo 4.0.2 EN-6) en el asistente del primer arranque. La app prepara una copia propia sin el actualizador del juego ni Discord y no modifica el original.

La `0.3.0-beta.1` estrena certificado de firma, así que las betas anteriores no pueden actualizarse a ella ni desde la app ni instalándola encima. Para pasar a la 0.3, exporta las partidas en **Copias de partidas**, desinstala la beta, instala la 0.3, importa tu Añil en el asistente y restaura el ZIP. Las versiones siguientes vuelven a actualizarse desde la app.

## Buscar e instalar

1. Guarda la partida y cierra el juego con **Salir**. Abre **Ajustes › Buscar actualizaciones** desde el menú del icono de Indigo o, antes de salir, desde el menú lateral del juego (gesto Atrás) en **Ajustes de Indigo**.
2. El canal estable se usa por defecto. Marca **Incluir versiones preliminares** si quieres recibir betas en esa consulta. La app consulta las releases públicas del repositorio y ofrece el mayor `versionCode` compatible.
3. Al confirmar la descarga se verifica la APK, incluido su tamaño, SHA-256, ABI, SDK mínimo, paquete y `versionCode`. El certificado de firma efectiva de la APK debe coincidir con el de la app instalada.
4. Si Android lo pide, permite instalar desde Indigo y vuelve a Ajustes. La instalación se confirma en el instalador del sistema. La app exige que el juego esté cerrado antes de entregarle la APK.
5. La nueva versión conserva el juego importado, las partidas y los ajustes. Al abrir el juego pone al día el perfil Android de la copia (los ajustes del motor que trae la app), sin volver a importarla. La versión instalada aparece al pie de **Ajustes**.

Una consulta sin publicaciones compatibles o un fallo de red permiten seguir usando el juego. La app ofrece abrir la página oficial para la instalación manual. Los archivos temporales de descarga viven en caché privada. [GitHub Releases](https://github.com/adrigm/indigo-recomp/releases).

## Guardar y recuperar partidas

Abre **Ajustes › Copias de partidas**. Si el juego está abierto, Ajustes ofrece cerrarlo; lo que no hayas guardado se pierde. Exporta el ZIP a una ubicación que puedas conservar y vuelve a importarlo desde ese mismo menú. La recuperación valida las entradas, tamaños y hashes antes de cambiar los slots. Una importación conserva una copia privada de los guardados previos, accesible desde **Recuperar copia anterior**. Mantén una copia externa para recuperar después de una desinstalación o cambiar de dispositivo.

Los ZIP de Windows creados por [anil-saves.ps1](../tools/anil-saves.ps1) usan el mismo formato. Restaura únicamente partidas propias o de un origen de confianza. Verificar el contenedor y la cabecera Marshal acredita su integridad de transporte. La carga efectiva depende de la compatibilidad con los datos del juego. La variante de diagnóstico tiene un paquete separado. Para pasar de ella a la beta, exporta las partidas, importa tu copia de Añil en el asistente de la beta y restaura el ZIP en **Copias de partidas**.

## Publicar una actualización

Mantén el certificado y el application ID. Sube `versionCode` para cada publicación, incluidas las betas. El empaquetado genera la APK ARM64 firmada, las fuentes correspondientes, los avisos, el informe de compilación depurado y `SHA256SUMS`. La release incluye `indigo-update.json` con `schemaVersion`, `applicationId`, `versionName`, `versionCode`, `releaseTag`, `channel`, `apkAssetName`, `abi`, `minSdk`, `sizeBytes`, `sha256`, `signingCertificateSha256` y `releaseNotesUrl`. La app resuelve los assets desde la release oficial. El manifiesto de actualización se genera de la APK firmada. [Compilación y publicación local](LOCAL-BUILDS.md).

Después de publicar, cualquier corrección requiere un tag y un código superiores. Si un usuario sale del canal preliminar y tiene una beta más nueva, debe esperar a una estable posterior. La descarga puede repetirse tras cancelar el instalador. Conserva una copia privada del almacén de firma: sin él, la siguiente versión obligaría otra vez a desinstalar. Desde la `0.3.0-beta.1` el almacén vive en el Mac del proyecto, con su contraseña en el Llavero ([detalles](LOCAL-BUILDS.md#firma-en-el-mac)). Para firmar en otro equipo, copia el almacén y su contraseña por separado en un medio privado. [Firma de APK de Android](https://developer.android.com/tools/apksigner).
