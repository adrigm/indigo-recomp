# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 7.0
<#
.SYNOPSIS
Importa una copia privada preparada a una carpeta nueva de la app debug.
.DESCRIPTION
Verifica el manifiesto local, espacio libre y hashes; sube un tar temporal
seekable a una ruta reservada. run-as extrae y verifica antes de promover la
carpeta privada temporal. No sustituye juegos existentes, no instala APK,
no inicia actividades ni lee partidas. Los fallos conservan el staging.
.EXAMPLE
pwsh -File tools/install-anil.ps1 -PreparedPath .local/anil-m2 -ValidateOnly
.EXAMPLE
pwsh -File tools/install-anil.ps1 -PreparedPath .local/anil-m2 -GameDirectoryName anil-m2
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [Parameter(Mandatory)][string]$PreparedPath,
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$')]
    [string]$ApplicationId = 'io.github.adrigm.indigo.diagnostic',
    [ValidatePattern('^[a-z0-9][a-z0-9._-]{0,80}$')]
    [string]$GameDirectoryName = ('anil-m2-' + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')),
    [ValidateRange(32, 4096)][int]$ReserveMiB = 256,
    [string]$AdbPath,
    [string]$TarPath,
    [switch]$ValidateOnly
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$localRoot = [IO.Path]::GetFullPath((Join-Path $projectRoot '.local'))
$preparedRoot = (Resolve-Path -LiteralPath $PreparedPath).Path.TrimEnd('\', '/')
if (-not (Test-Path -LiteralPath $preparedRoot -PathType Container) -or
    -not $preparedRoot.StartsWith($localRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'PreparedPath debe ser una carpeta privada dentro de .local de este proyecto.'
}
$allEntries = @(Get-Item -LiteralPath $preparedRoot -Force) + @(Get-ChildItem -LiteralPath $preparedRoot -Recurse -Force)
if (@($allEntries | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count) { throw 'No se admiten enlaces en la copia preparada.' }
$manifestPath = Join-Path $preparedRoot 'indigo-prepared.json'
$checksumPath = Join-Path $preparedRoot 'indigo-files.sha256'
$manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
if ($manifest.schema -cne 'indigo.anil.prepared.v1' -or $manifest.profile -cne 'anil-fixed-android-m2' -or $manifest.launchable -ne $true) {
    throw 'Se requiere una copia lanzable del perfil Android, no ResourcesOnly ni scripts originales sin transformar.'
}
$expectedPaths = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
$checksumLines = [Collections.Generic.List[string]]::new()
$totalBytes = [long]0
foreach ($file in $manifest.files) {
    $relative = [string]$file.path
    if (-not $relative -or $relative -match '[\x00-\x1f\\]' -or $relative.StartsWith('/') -or
        $relative.StartsWith('-') -or @($relative.Split('/') | Where-Object { $_ -in @('','..','.') }).Count -or
        $file.sha256 -cnotmatch '^[a-f0-9]{64}$' -or [long]$file.sizeBytes -lt 0 -or -not $expectedPaths.Add($relative)) {
        throw 'El manifiesto contiene una ruta o hash no valido.'
    }
    $rootFiles = @('Game.ini','mkxp.json','soundfont.sf2','indigo-android.rb','indigo-bundle-report.json','indigo-transform.log')
    $extension = [IO.Path]::GetExtension($relative).ToLowerInvariant()
    $allowed = $relative -cin $rootFiles -or
        ($relative -cmatch '^Audio/' -and $extension -in @('.ogg','.wav','.mp3','.mid','.midi','.flac','.opus')) -or
        ($relative -cmatch '^Graphics/' -and $extension -in @('.png','.jpg','.jpeg','.bmp','.gif')) -or
        ($relative -cmatch '^Fonts/' -and $extension -in @('.ttf','.otf')) -or
        $relative -cmatch '^Data/[^/]+\.(dat|rxdata)$' -or $relative -cin @('indigo-ruby/socket.rb','indigo-ruby/ipaddr.rb')
    if (-not $allowed -or $relative -match '(?i)\.(exe|dll|lnk|jar|bat|cmd|ps1|py|so|sav|bak|save)$' -or
        $relative -match '(?i)^Data/(Game|Partida[^/]*|Auto[^/]*|Backup[^/]*|Save[^/]*|ScriptsBackup)\.rxdata$' -or
        $relative -match '(?i)^(poke_updater|Plugins|Ruby Library[^/]*)(/|$)') {
        throw 'El manifiesto incluye una ruta excluida del perfil privado Android.'
    }
    $hostFile = Join-Path $preparedRoot $relative
    if (-not (Test-Path -LiteralPath $hostFile -PathType Leaf) -or
        (Get-Item -LiteralPath $hostFile).Length -ne [long]$file.sizeBytes -or
        (Get-FileHash -LiteralPath $hostFile -Algorithm SHA256).Hash.ToLowerInvariant() -cne $file.sha256) {
        throw 'La copia preparada ha cambiado o esta incompleta; no se transmite.'
    }
    $totalBytes += [long]$file.sizeBytes
    $checksumLines.Add("$($file.sha256)  $relative")
}
if ($expectedPaths.Count -ne [int]$manifest.fileCount -or $totalBytes -ne [long]$manifest.totalBytes) { throw 'Los totales del manifiesto no coinciden.' }
foreach ($required in @('Game.ini','mkxp.json','indigo-android.rb','indigo-bundle-report.json','Data/Scripts.rxdata','Data/PluginScripts.rxdata','indigo-ruby/socket.rb','indigo-ruby/ipaddr.rb')) {
    if (-not $expectedPaths.Contains($required)) { throw 'Falta un componente obligatorio del perfil Android.' }
}
$bundleReport = Get-Content -LiteralPath (Join-Path $preparedRoot 'indigo-bundle-report.json') -Raw | ConvertFrom-Json
foreach ($relative in @('Data/Scripts.rxdata','Data/PluginScripts.rxdata')) {
    $expectedBundleHash = $bundleReport.outputBundleSha256.PSObject.Properties[$relative].Value
    $actualBundleHash = (Get-FileHash -LiteralPath (Join-Path $preparedRoot $relative) -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($expectedBundleHash -cne $actualBundleHash) { throw 'El bundle no coincide con el informe de transformacion.' }
}
$manifestSha256 = (Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash.ToLowerInvariant()
$checksumLines.Add("$manifestSha256  indigo-prepared.json")
$expectedChecksumText = ($checksumLines -join "`n") + "`n"
if ([IO.File]::ReadAllText($checksumPath) -cne $expectedChecksumText) { throw 'El archivo de checksums no coincide con el manifiesto.' }
$checksumSha256 = (Get-FileHash -LiteralPath $checksumPath -Algorithm SHA256).Hash.ToLowerInvariant()
$null = $expectedPaths.Add('indigo-prepared.json')
$null = $expectedPaths.Add('indigo-files.sha256')
$actualFiles = @($allEntries | Where-Object { -not $_.PSIsContainer })
if ($actualFiles.Count -ne $expectedPaths.Count) { throw 'Hay archivos extra o resultados previos en la copia preparada.' }
foreach ($file in $actualFiles) {
    if (-not $expectedPaths.Contains([IO.Path]::GetRelativePath($preparedRoot, $file.FullName).Replace('\', '/'))) { throw 'La copia contiene un archivo no inventariado.' }
}
Write-Output "Copia local verificada: $($manifest.fileCount) archivos de perfil, $totalBytes bytes."
if ($ValidateOnly) { return }

if (-not $AdbPath) {
    $sdkRoots = @($env:ANDROID_SDK_ROOT,$env:ANDROID_HOME)
    if ($env:LOCALAPPDATA) { $sdkRoots += Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
    foreach ($sdkRoot in $sdkRoots) {
        if ($sdkRoot -and (Test-Path -LiteralPath (Join-Path $sdkRoot 'platform-tools/adb.exe') -PathType Leaf)) {
            $AdbPath = Join-Path $sdkRoot 'platform-tools/adb.exe'; break
        }
    }
    if (-not $AdbPath) { $AdbPath = (Get-Command adb -ErrorAction SilentlyContinue).Source }
}
if (-not $TarPath -and $env:WINDIR) { $TarPath = Join-Path $env:WINDIR 'System32/tar.exe' }
if (-not $AdbPath -or -not (Test-Path -LiteralPath $AdbPath -PathType Leaf)) { throw 'No se encuentra ADB; indica -AdbPath.' }
if (-not $TarPath -or -not (Test-Path -LiteralPath $TarPath -PathType Leaf)) { throw 'No se encuentra tar; indica -TarPath.' }
$AdbPath = (Resolve-Path -LiteralPath $AdbPath).Path
$TarPath = (Resolve-Path -LiteralPath $TarPath).Path
if (-not $PSCmdlet.ShouldProcess("$ApplicationId`:files/games/$GameDirectoryName", 'Importar copia privada nueva mediante tar y run-as, sin sobrescribir')) { return }

$token = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,8)
$relativeRun = '.local/android-tests/install-anil-' + $token
$runDirectory = Join-Path $projectRoot $relativeRun
[IO.Directory]::CreateDirectory($runDirectory) | Out-Null
$remoteStage = 'files/indigo-imports/stage-' + $token
$remoteFinal = 'files/games/' + $GameDirectoryName
$remoteLock = 'files/indigo-imports/lock-' + $GameDirectoryName
function ConvertTo-AnilShellQuote([string]$Value) { "'" + $Value.Replace("'", "'\''") + "'" }
function Get-AnilRunAsCommand([string]$Script) {
    "run-as $ApplicationId sh -c " + (ConvertTo-AnilShellQuote $Script.Replace("`r`n","`n").Replace("`r","`n"))
}
function Invoke-AnilAdb([string[]]$Arguments, [string]$LogName) {
    $lines = @(& $AdbPath @Arguments 2>&1 | ForEach-Object { "$_" })
    $exitCode = $LASTEXITCODE
    $lines | Set-Content -LiteralPath (Join-Path $runDirectory $LogName) -Encoding utf8
    if ($exitCode -ne 0) { throw "ADB rechazo el paso; consulta el registro privado $relativeRun/$LogName." }
    $lines -join "`n"
}
$connection = Invoke-AnilAdb -Arguments @('get-state') -LogName 'connection.txt'
if ($connection.Trim() -cne 'device') { throw 'Se necesita exactamente un dispositivo autorizado.' }
$preflight = @'
set -eu
if [ -L files ] || [ -L files/games ] || [ -L files/indigo-imports ]; then exit 72; fi
if [ -e __FINAL__ ] || [ -L __FINAL__ ]; then echo 'REJECT: target exists'; exit 73; fi
df -Pk .
'@
$diskOutput = Invoke-AnilAdb -Arguments @('shell',(Get-AnilRunAsCommand $preflight.Replace('__FINAL__',$remoteFinal))) -LogName 'preflight-space.txt'
function Get-AnilDiskInfo([string]$OutputText) {
    $line = @($OutputText -split "`n" | Where-Object { $_.Trim() })[-1].Trim()
    $fields = $line -split '\s+'
    if ($fields.Count -lt 4 -or $fields[3] -notmatch '^\d+$') { throw 'No se pudo interpretar el espacio libre Android.' }
    [pscustomobject]@{FileSystem=$fields[0];AvailableBytes=[long]$fields[3] * 1024}
}
$appDisk = Get-AnilDiskInfo $diskOutput
$availableBytes = $appDisk.AvailableBytes
$requiredBytes = $totalBytes + (Get-Item -LiteralPath $manifestPath).Length + (Get-Item -LiteralPath $checksumPath).Length + [long]$ReserveMiB * 1MB
if ($availableBytes -lt $requiredBytes) { throw 'No hay espacio suficiente en Android para la nueva copia y reserva; no se transmite.' }

$fileListPath = Join-Path $runDirectory 'tar-files.txt'
$tarFileNames = @($manifest.files | ForEach-Object { [string]$_.path }) + @('indigo-prepared.json','indigo-files.sha256')
[IO.File]::WriteAllText($fileListPath, ($tarFileNames -join "`n") + "`n", [Text.UTF8Encoding]::new($false))
$importScript = @'
set -eu
umask 077
if [ -L files ] || [ -L files/games ] || [ -L files/indigo-imports ]; then exit 72; fi
if [ -e __FINAL__ ] || [ -L __FINAL__ ]; then exit 73; fi
printf '%s\n' '__TAR_SHA__  __REMOTE_TAR__' | sha256sum -c -
mkdir -p files/games files/indigo-imports
mkdir __LOCK__
trap 'rmdir __LOCK__ 2>/dev/null || true' EXIT
mkdir __STAGE__
tar -xf __REMOTE_TAR__ -C __STAGE__
cd __STAGE__
printf '%s\n' '__CHECKSUM_SHA__  indigo-files.sha256' | sha256sum -c -
sha256sum -c indigo-files.sha256
if [ "$(find . -type f | wc -l)" -ne __FILE_COUNT__ ]; then exit 74; fi
if [ "$(find . -type l | wc -l)" -ne 0 ]; then exit 75; fi
cd ../..
if [ -e games/__GAME_NAME__ ] || [ -L games/__GAME_NAME__ ]; then exit 73; fi
mv -nT indigo-imports/stage-__TOKEN__ games/__GAME_NAME__
if [ -e indigo-imports/stage-__TOKEN__ ]; then exit 76; fi
printf '%s\n' '__MANIFEST_SHA__  games/__GAME_NAME__/indigo-prepared.json' | sha256sum -c -
echo 'INDIGO_ANIL_IMPORT_OK:__TOKEN__:__MANIFEST_SHA__'
'@
# cd ../.. above returns to files/, so the EXIT lock cleanup is absolute.
$appDirectory = (Invoke-AnilAdb -Arguments @('shell',(Get-AnilRunAsCommand 'pwd')) -LogName 'app-directory.txt').Trim()
if ($appDirectory -notmatch '^/data/(user/[0-9]+|data)/[A-Za-z0-9_.]+$') { throw 'run-as devolvio una carpeta de aplicacion inesperada.' }
$expectedSentinel = 'INDIGO_ANIL_IMPORT_OK:' + $token + ':' + $manifestSha256
$postflight = @'
set -eu
if [ -e __STAGE__ ] || [ -L __STAGE__ ]; then echo 'REJECT: staging remains'; exit 81; fi
if [ -e __LOCK__ ] || [ -L __LOCK__ ]; then echo 'REJECT: import lock remains'; exit 82; fi
if [ ! -d __FINAL__ ] || [ -L __FINAL__ ]; then echo 'REJECT: final directory absent or symlink'; exit 83; fi
cd __FINAL__
printf '%s\n' '__MANIFEST_SHA__  indigo-prepared.json' '__CHECKSUM_SHA__  indigo-files.sha256' | sha256sum -c -
sha256sum -c indigo-files.sha256
if [ "$(find . -type f | wc -l)" -ne __FILE_COUNT__ ]; then exit 84; fi
echo 'INDIGO_ANIL_POSTFLIGHT_OK:__TOKEN__:__MANIFEST_SHA__'
'@
$postflight = $postflight.Replace('__STAGE__',$remoteStage).Replace('__LOCK__',$remoteLock).Replace('__FINAL__',$remoteFinal).
    Replace('__MANIFEST_SHA__',$manifestSha256).Replace('__CHECKSUM_SHA__',$checksumSha256).Replace('__FILE_COUNT__',"$($expectedPaths.Count)").Replace('__TOKEN__',$token)
$postflightSentinel = 'INDIGO_ANIL_POSTFLIGHT_OK:' + $token + ':' + $manifestSha256
$localTar = Join-Path $runDirectory 'payload.tar'
$remoteTar = $null
$archiveBytes = [long]0
$archiveSha256 = $null
$operationError = $null
$cleanupErrors = [Collections.Generic.List[string]]::new()
$localTarEstimate = $totalBytes + [long]$expectedPaths.Count * 4096 + 8MB
$localFree = [IO.DriveInfo]::new([IO.Path]::GetPathRoot($runDirectory)).AvailableFreeSpace
if ($localFree -lt ($localTarEstimate + [long]$ReserveMiB * 1MB)) { throw 'No hay espacio local suficiente para el tar temporal y su reserva.' }
Write-Output "Preparando tar temporal verificable; evidencia en $relativeRun."
try {
    $tarOutput = @(& $TarPath -cf $localTar -C $preparedRoot -T $fileListPath 2>&1 | ForEach-Object { "$_" })
    $tarExit = $LASTEXITCODE
    $tarOutput | Set-Content -LiteralPath (Join-Path $runDirectory 'tar-create.txt') -Encoding utf8
    if ($tarExit -ne 0 -or -not (Test-Path -LiteralPath $localTar -PathType Leaf)) { throw 'No se pudo crear el tar temporal local.' }
    $archiveBytes = [long](Get-Item -LiteralPath $localTar).Length
    if ($archiveBytes -le 0) { throw 'El tar temporal esta vacio.' }
    $archiveSha256 = (Get-FileHash -LiteralPath $localTar -Algorithm SHA256).Hash.ToLowerInvariant()
    $tempDiskText = Invoke-AnilAdb -Arguments @('shell','df','-Pk','/data/local/tmp') -LogName 'temporary-space.txt'
    $tempDisk = Get-AnilDiskInfo $tempDiskText
    if ($tempDisk.FileSystem -ceq $appDisk.FileSystem) {
        if ([Math]::Min($availableBytes,$tempDisk.AvailableBytes) -lt ($requiredBytes + $archiveBytes)) { throw 'La particion Android no tiene espacio para tar, destino nuevo y reserva.' }
    } elseif ($tempDisk.AvailableBytes -lt ($archiveBytes + [long]$ReserveMiB * 1MB)) { throw 'No hay espacio para el tar temporal Android y su reserva.' }
    $reservedPath = (Invoke-AnilAdb -Arguments @('shell','mktemp','/data/local/tmp/indigo-anil-XXXXXXXX') -LogName 'temporary-reserve.txt').Trim()
    if ($reservedPath -cnotmatch '^/data/local/tmp/indigo-anil-[A-Za-z0-9]{6,32}$') { throw 'mktemp devolvio una ruta inesperada; no se usa ni elimina esa ruta.' }
    $remoteTar = $reservedPath
    $null = Invoke-AnilAdb -Arguments @('push',$localTar,$remoteTar) -LogName 'tar-push.txt'
    $null = Invoke-AnilAdb -Arguments @('shell','chmod','644',$remoteTar) -LogName 'tar-readable.txt'
    # Recheck free space after the tar has actually consumed its blocks.
    $remainingDisk = Get-AnilDiskInfo (Invoke-AnilAdb -Arguments @('shell',(Get-AnilRunAsCommand 'df -Pk .')) -LogName 'space-before-extract.txt')
    if ($remainingDisk.AvailableBytes -lt $requiredBytes) { throw 'El espacio libre cambio antes de extraer; se cancela sin crear el juego.' }
    $resolvedImport = $importScript.Replace('__LOCK__', ($appDirectory + '/' + $remoteLock)).Replace('__STAGE__',$remoteStage).
        Replace('__FINAL__',$remoteFinal).Replace('__CHECKSUM_SHA__',$checksumSha256).Replace('__FILE_COUNT__',"$($expectedPaths.Count)").
        Replace('__GAME_NAME__',$GameDirectoryName).Replace('__TOKEN__',$token).Replace('__MANIFEST_SHA__',$manifestSha256).
        Replace('__TAR_SHA__',$archiveSha256).Replace('__REMOTE_TAR__',$remoteTar)
    $importOutput = Invoke-AnilAdb -Arguments @('shell','-T',(Get-AnilRunAsCommand $resolvedImport)) -LogName 'import.txt'
    if (($importOutput -split '\r?\n') -cnotcontains $expectedSentinel) { throw 'Falta el sentinel remoto; no se registra exito aunque ADB devuelva cero.' }
    $postflightOutput = Invoke-AnilAdb -Arguments @('shell','-T',(Get-AnilRunAsCommand $postflight)) -LogName 'postflight.txt'
    if (($postflightOutput -split '\r?\n') -cnotcontains $postflightSentinel) { throw 'El postflight independiente no confirmo la importacion; no se registra exito.' }
} catch {
    $operationError = $_
} finally {
    # Only the exact path reserved by mktemp is eligible for remote deletion.
    if ($remoteTar -and $remoteTar -cmatch '^/data/local/tmp/indigo-anil-[A-Za-z0-9]{6,32}$') {
        try { $null = Invoke-AnilAdb -Arguments @('shell',"rm -f -- $remoteTar && test ! -e $remoteTar") -LogName 'temporary-cleanup.txt' }
        catch { $cleanupErrors.Add('No se pudo eliminar el tar remoto reservado; consulta temporary-cleanup.txt.') }
    }
    # This non-recursive removal targets only our new local temporary archive.
    if ($localTar -ceq (Join-Path $runDirectory 'payload.tar') -and (Test-Path -LiteralPath $localTar -PathType Leaf)) {
        try { Remove-Item -LiteralPath $localTar -Force }
        catch { $cleanupErrors.Add('No se pudo eliminar el tar temporal local.') }
    }
}
if ($operationError) { throw $operationError }
if ($cleanupErrors.Count) { throw ($cleanupErrors -join ' ') }
$report = [ordered]@{
    schema='indigo.anil.install.v1';status='imported-postflight-verified';installedUtc=[DateTime]::UtcNow.ToString('o');applicationId=$ApplicationId
    destination=$remoteFinal;preparedManifestSha256=$manifestSha256;checksumFileSha256=$checksumSha256
    fileCount=$expectedPaths.Count;payloadBytes=$totalBytes;availableBytesBeforeImport=$availableBytes
    existingGamePolicy='Refuse existing destination; stage separately and promote with mv -nT only after verification.'
    transport='adb-push-seekable-tar-run-as';archiveSha256=$archiveSha256;archiveBytes=$archiveBytes
    transferSentinelVerified=$true;independentPostflightVerified=$true;temporaryArchivesRemoved=$true
    activityStarted=$false;gameplayValidated=$false
}
$report | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $runDirectory 'report.json') -Encoding utf8
Write-Output "Importacion verificada: $ApplicationId`:$remoteFinal. No se ha iniciado el juego."
Write-Output "Informe privado: $relativeRun/report.json"
