# M1: entorno y runtime ARM64 local

Registro del 7 de diciembre de 2026. **M1 sigue abierto: no se ha compilado ni instalado una APK.** No se ha usado GitHub Actions.

## Preparación ejecutada

- Revisados el plan, las reglas del repositorio y el runtime candidato `88d16d3fbce67e74a0d219e2ab9e81588184b1a2`.
- Instalado Microsoft WSL **3.0.5** desde el paquete oficial, mediante WinGet, verificando el hash del instalador. La instalación ordinaria encontró el requisito de administrador; el proceso elevado completó la instalación.
- Ejecutado `wsl --install --no-distribution --no-launch`. Windows habilitó **VirtualMachinePlatform**, terminó correctamente y comunicó que debe reiniciarse para aplicar los cambios. No se reinició automáticamente.
- Descargado Ubuntu Base **24.04.5 amd64**, comprobado contra el SHA-256 oficial fijado en [environment.lock.json](../environment.lock.json).
- Thor accesible mediante ADB y compatible con ARM64. No se ha instalado ni lanzado una app del proyecto durante esta etapa.
- GitHub Actions sigue desactivado; la consulta del repositorio devuelve cero ejecuciones.

## Bloqueo comprobado

El intento real de importar la distribución local `IndigoBuild` con WSL2 falló con:

```text
Wsl/Service/RegisterDistro/CreateVm/HCS/HCS_E_SERVICE_NOT_AVAILABLE
```

El servicio no puede iniciar la máquina Linux antes de aplicar la habilitación de la plataforma virtual. La siguiente acción necesaria es **reiniciar Windows** y volver a comprobar el arranque de WSL2. No se ha sustituido la compilación local por una descarga de APK o un build remoto.

Los logs completos de instalación e importación están en `.local/setup/`, excluidos de Git. No publicar esos logs sin depurarlos.

## Herramientas preparadas

| Archivo | Función | Comprobación realizada |
| --- | --- | --- |
| `tools/setup-local-environment.ps1` | Verificar imagen Ubuntu, registrar la distribución dedicada y arrancar el bootstrap Linux | Modo `-DownloadOnly` ejecutado; importación bloqueada por Windows |
| `tools/build-runtime.ps1` | Coordinar preparación y build ARM64 en WSL2 local | Sintaxis PowerShell; build pendiente |
| `tools/prepare-runtime-smoke.ps1` | Generar un juego de prueba original en `.local/runtime-smoke/` | Generador ejecutado; bundle Marshal/Zlib determinista |
| `diagnostics/runtime-smoke/` | Gráficos, entrada, tono generado y evidencia JSON del motor | Paquete verificado; ejecución Ruby/Android pendiente |
| `tools/test-runtime-android.ps1` | Verificar application ID, instalar APK e inspeccionar Activity/proceso | Sintaxis; no se ha ejecutado sobre una APK |
| `tools/install-runtime-smoke.ps1` | Verificar y copiar únicamente el fixture propio mediante `run-as` | Modo `-ValidateOnly` ejecutado; despliegue pendiente de APK |

Los locks fijan el runtime, 13 dependencias nativas Git, tres submódulos, archivos fuente Ruby/libiconv, herramientas Android y Gradle. Se comprobaron formatos y coherencia de los locks, sintaxis Bash y PowerShell y la generación del fixture. Los paquetes APT y la línea base de verificación Maven todavía no están congelados; el build registrará lo instalado. Hasta ejecutar Linux después del reinicio, estas herramientas son preparación revisada, no una cadena de compilación validada.

## Continuación tras reiniciar

Desde la raíz del proyecto, en PowerShell 7:

```powershell
pwsh -File tools/build-runtime.ps1 -Jobs 12
```

La orden preparará una distribución WSL2 dedicada y compilará en su sistema de archivos Linux, dejando informes y artefactos en `.local/`. Si falla, conservar el log y corregir la causa antes de instalar nada en la Thor. No se necesitan credenciales ni workflows de GitHub Actions.

Cuando exista la APK, comprobar manifest, firma, ABI y checksum; instalar la variante de diagnóstico con identidad propia. Preparar e importar el fixture original y seleccionarlo desde el launcher. Verificar evidencia de ejecución del motor, imagen, entrada y audio por separado: que se abra la biblioteca de juegos no demuestra que Ruby/SDL estén ejecutando el diagnóstico.

La validación de Añil y la retirada funcional de su actualizador y Discord pertenecen a M2. La copia privada del juego permanece intacta.

## Fuentes

- [Microsoft: instalación de WSL](https://learn.microsoft.com/windows/wsl/install).
- [Microsoft WSL 3.0.5](https://github.com/microsoft/WSL/releases/tag/3.0.5).
- [Ubuntu Base 24.04 y checksums](https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/).
