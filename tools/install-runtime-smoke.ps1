# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 7.0
<#
.SYNOPSIS
Copia el fixture original runtime-smoke al almacenamiento de una app debug.
.DESCRIPTION
Solo admite los seis archivos del generador en una carpeta dentro de .local.
Verifica manifiesto y hashes antes de usar ADB. Usa run-as para crear un destino
nuevo files/games/runtime-smoke; si ya existe, rechaza sin sobrescribirlo.
No instala APK, no inicia actividades y no borra archivos ni resultados previos.
Los temporales propios del despliegue y logs se conservan para diagnostico.
.EXAMPLE
pwsh -File tools/prepare-runtime-smoke.ps1 -RunId first-arm64
pwsh -File tools/install-runtime-smoke.ps1 -ValidateOnly
pwsh -File tools/install-runtime-smoke.ps1
El ultimo comando modifica el dispositivo; los dos primeros solo el equipo local.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [string]$FixturePath = (Join-Path (Split-Path -Parent $PSScriptRoot) '.local/runtime-smoke'),

    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$')]
    [string]$ApplicationId = 'io.github.adrigm.indigo.diagnostic',

    [string]$AdbPath,

    [switch]$ValidateOnly
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$localRoot = [IO.Path]::GetFullPath((Join-Path $projectRoot '.local'))
$fixtureRoot = (Resolve-Path -LiteralPath $FixturePath).Path.TrimEnd([IO.Path]::DirectorySeparatorChar)
if (-not (Test-Path -LiteralPath $fixtureRoot -PathType Container) -or
    -not $fixtureRoot.StartsWith($localRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'FixturePath debe ser una carpeta dentro de .local de este proyecto.'
}
$rootItem = Get-Item -LiteralPath $fixtureRoot -Force
if ($rootItem.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'El fixture no puede ser un enlace.' }
$expectedFiles = @('Game.ini', 'mkxp.json', 'main.rb', 'smoke.conf', 'fixture-manifest.json', 'Data/Scripts.rxdata')
$entries = @(Get-ChildItem -LiteralPath $fixtureRoot -Recurse -Force)
foreach ($entry in $entries) {
    if ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'El fixture no puede contener enlaces.' }
    $relative = [IO.Path]::GetRelativePath($fixtureRoot, $entry.FullName).Replace('\', '/')
    if ($entry.PSIsContainer) {
        if ($relative -cne 'Data') { throw 'El fixture contiene una carpeta inesperada.' }
    } elseif ($expectedFiles -cnotcontains $relative) {
        throw 'El fixture contiene archivos inesperados o resultados previos; preservalos y genera una carpeta limpia.'
    }
}
$files = @($entries | Where-Object { -not $_.PSIsContainer })
if ($files.Count -ne $expectedFiles.Count) { throw 'Faltan archivos del fixture; ejecuta prepare-runtime-smoke.ps1.' }
foreach ($relative in $expectedFiles) {
    if (-not (Test-Path -LiteralPath (Join-Path $fixtureRoot $relative) -PathType Leaf)) {
        throw 'Falta un archivo obligatorio del fixture.'
    }
}
$manifest = Get-Content -LiteralPath (Join-Path $fixtureRoot 'fixture-manifest.json') -Raw | ConvertFrom-Json
if ($manifest.schema -cne 'indigo.runtime-smoke.fixture.v1' -or
    $manifest.runId -cnotmatch '^[a-zA-Z0-9._-]{1,64}$' -or
    $manifest.sourceSha256 -cnotmatch '^[a-f0-9]{64}$' -or
    $manifest.scriptsSha256 -cnotmatch '^[a-f0-9]{64}$') {
    throw 'El manifiesto no corresponde al fixture runtime-smoke esperado.'
}
$hashes = [ordered]@{}
foreach ($relative in $expectedFiles) {
    $hashes[$relative] = (Get-FileHash -LiteralPath (Join-Path $fixtureRoot $relative) -Algorithm SHA256).Hash.ToLowerInvariant()
}
if ($hashes['main.rb'] -cne $manifest.sourceSha256 -or $hashes['Data/Scripts.rxdata'] -cne $manifest.scriptsSha256) {
    throw 'Los hashes del fixture no coinciden con su manifiesto; vuelve a generarlo.'
}
foreach ($relative in @('Game.ini', 'mkxp.json', 'main.rb')) {
    $template = Join-Path $projectRoot "diagnostics/runtime-smoke/$relative"
    if ($hashes[$relative] -cne (Get-FileHash -LiteralPath $template -Algorithm SHA256).Hash.ToLowerInvariant()) {
        throw 'El fixture difiere del contenido propio de diagnostics/runtime-smoke; vuelve a generarlo.'
    }
}
Write-Output "Fixture local validado: seis archivos, runId $($manifest.runId)."
if ($ValidateOnly) { return }

if (-not $AdbPath) {
    $sdkRoots = @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME)
    if ($env:LOCALAPPDATA) { $sdkRoots += Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
    foreach ($sdkRoot in $sdkRoots) {
        if (-not $sdkRoot) { continue }
        $candidate = Join-Path $sdkRoot 'platform-tools/adb.exe'
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { $AdbPath = $candidate; break }
    }
    if (-not $AdbPath) { $AdbPath = (Get-Command adb -ErrorAction SilentlyContinue).Source }
}
if (-not $AdbPath) { throw 'No se encuentra ADB; indica -AdbPath.' }
$AdbPath = (Resolve-Path -LiteralPath $AdbPath).Path
if (-not $PSCmdlet.ShouldProcess($ApplicationId, 'Copiar solo el fixture propio mediante run-as a files/games/runtime-smoke nuevo')) {
    return
}

$token = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ') + '-' + [Guid]::NewGuid().ToString('N').Substring(0, 8)
$relativeRun = '.local/android-tests/install-smoke-' + $token
$runDirectory = Join-Path $projectRoot $relativeRun
New-Item -ItemType Directory -Path $runDirectory -Force | Out-Null
$remoteStage = '/data/local/tmp/indigo-runtime-smoke-' + $token

function Invoke-SmokeAdb {
    param([string[]]$Arguments, [string]$LogName)
    $lines = @(& $AdbPath @Arguments 2>&1 | ForEach-Object { "$_" })
    $exitCode = $LASTEXITCODE
    $lines | Set-Content -LiteralPath (Join-Path $runDirectory $LogName) -Encoding utf8
    if ($exitCode -ne 0) {
        throw "ADB rechazo el paso. No se ha borrado ningun dato; consulta $relativeRun/$LogName."
    }
    $lines -join "`n"
}
function ConvertTo-SmokeShellQuote([string]$Value) {
    "'" + $Value.Replace("'", "'\''") + "'"
}
function Invoke-SmokeRunAs([string]$Script, [string]$LogName) {
    # Windows checkouts may use CRLF; Android sh must receive LF commands.
    $Script = $Script.Replace("`r`n", "`n").Replace("`r", "`n")
    $command = "run-as $ApplicationId sh -c " + (ConvertTo-SmokeShellQuote $Script)
    Invoke-SmokeAdb -Arguments @('shell', $command) -LogName $LogName
}

$connection = Invoke-SmokeAdb -Arguments @('get-state') -LogName 'connection.txt'
if ($connection.Trim() -cne 'device') { throw 'Se necesita exactamente un dispositivo autorizado.' }
$preflight = @'
set -eu
if [ -L files ] || [ -L files/games ]; then
  echo 'REJECT: parent is a symlink'
  exit 72
fi
if [ -e files/games/runtime-smoke ] || [ -L files/games/runtime-smoke ]; then
  echo 'REJECT: destination exists; preserve it before a new deployment'
  exit 73
fi
echo 'READY: new fixture destination'
'@
$null = Invoke-SmokeRunAs -Script $preflight -LogName 'destination-preflight.txt'
$null = Invoke-SmokeAdb -Arguments @('shell', "mkdir -m 755 $remoteStage && mkdir -m 755 $remoteStage/Data") -LogName 'stage-create.txt'
foreach ($relative in $expectedFiles) {
    $logName = 'push-' + $relative.Replace('/', '-') + '.txt'
    $null = Invoke-SmokeAdb -Arguments @('push', (Join-Path $fixtureRoot $relative), "$remoteStage/$relative") -LogName $logName
}
$checkLines = @()
foreach ($relative in $expectedFiles) { $checkLines += "$($hashes[$relative])  $remoteStage/$relative" }
$remoteChecks = ($checkLines -join "`n") + "`n"
$copyScript = @'
set -eu
if [ -L files ] || [ -L files/games ]; then exit 72; fi
if [ -e files/games/runtime-smoke ] || [ -L files/games/runtime-smoke ]; then exit 73; fi
printf '%s' '__CHECKS__' | sha256sum -c -
umask 077
mkdir -p files/games
# mkdir is exclusive: it refuses an existing game or a previous smoke run.
mkdir files/games/runtime-smoke
mkdir files/games/runtime-smoke/Data
cp __STAGE__/Game.ini files/games/runtime-smoke/Game.ini
cp __STAGE__/mkxp.json files/games/runtime-smoke/mkxp.json
cp __STAGE__/main.rb files/games/runtime-smoke/main.rb
cp __STAGE__/smoke.conf files/games/runtime-smoke/smoke.conf
cp __STAGE__/fixture-manifest.json files/games/runtime-smoke/fixture-manifest.json
cp __STAGE__/Data/Scripts.rxdata files/games/runtime-smoke/Data/Scripts.rxdata
printf '%s' '__FINAL_CHECKS__' | sha256sum -c -
echo 'COPIED: original diagnostic fixture; no activity started'
'@
$finalChecks = $remoteChecks.Replace($remoteStage + '/', 'files/games/runtime-smoke/')
$copyScript = $copyScript.Replace('__CHECKS__', $remoteChecks).Replace('__FINAL_CHECKS__', $finalChecks).Replace('__STAGE__', $remoteStage)
$null = Invoke-SmokeRunAs -Script $copyScript -LogName 'copy-and-verify.txt'
$report = [ordered]@{
    schema = 'indigo.runtime-smoke.install.v1'
    installedUtc = [DateTime]::UtcNow.ToString('o')
    applicationId = $ApplicationId
    runId = $manifest.runId
    destination = 'files/games/runtime-smoke'
    fileSha256 = $hashes
    temporarySource = $remoteStage
    priorDestinationPolicy = 'Refuse any existing destination; no overwrite, backup or deletion.'
    activityStarted = $false
    runtimeExecutionValidated = $false
}
$report | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $runDirectory 'report.json') -Encoding utf8
Write-Output "Fixture copiado y hashes verificados en $ApplicationId`:files/games/runtime-smoke."
Write-Output "Evidencia privada: $relativeRun/report.json."
Write-Output 'No se ha iniciado el motor. Selecciona despues el fixture desde el launcher o diagnostico.'
