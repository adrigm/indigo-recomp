# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 7.0
<#
.SYNOPSIS
Instala una APK explicita y registra su arranque y logcat privado por PID.
.DESCRIPTION
No borra datos, no desinstala, no lee partidas y no limpia el logcat global.
Exige el componente de lanzamiento: no intenta descubrirlo ni adivinarlo.
La instalacion con -r conserva los datos existentes. Los registros sin depurar
se guardan exclusivamente en .local/android-tests/, excluido de Git.
El proceso por defecto es el de la aplicacion/launcher, no el motor :game.
Un PID vivo o un log de launcher no acreditan ejecucion del motor Ruby/SDL.
.PARAMETER ProcessName
Proceso a observar. Por defecto ApplicationId. Para observar el motor existente,
indica ApplicationId:game; este parametro no inicia el juego ni cambia la Activity.
.EXAMPLE
pwsh -File tools/test-runtime-android.ps1 -ApkPath .local/artifacts/runtime-debug.apk -Component io.github.adrigm.indigo.diagnostic/com.hatkid.mkxpz.launcher.LauncherActivity
El componente del ejemplo debe contrastarse con el manifest de la APK real.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [Parameter(Mandatory)]
    [ValidateNotNullOrEmpty()]
    [string]$ApkPath,

    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$')]
    [string]$ApplicationId = 'io.github.adrigm.indigo.diagnostic',

    [Parameter(Mandatory)]
    [ValidateNotNullOrEmpty()]
    [string]$Component,

    [string]$ProcessName,

    [ValidateRange(1, 60)]
    [int]$CaptureSeconds = 15,

    [ValidatePattern('^[a-fA-F0-9]{40}$')]
    [string]$SourceCommit,

    [string]$AdbPath,
    [string]$Aapt2Path
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$resolvedApk = (Resolve-Path -LiteralPath $ApkPath).Path
if (-not (Test-Path -LiteralPath $resolvedApk -PathType Leaf) -or
    [IO.Path]::GetExtension($resolvedApk) -ine '.apk') {
    throw 'ApkPath debe indicar un archivo APK existente.'
}
if ($Component -cnotmatch ('^' + [regex]::Escape($ApplicationId) + '/(?:\.?[A-Za-z_$][A-Za-z0-9_$]*)(?:\.[A-Za-z_$][A-Za-z0-9_$]*)*$')) {
    throw 'Component debe tener formato applicationId/clase y corresponder a ApplicationId.'
}
if (-not $ProcessName) { $ProcessName = $ApplicationId }
if ($ProcessName -cnotmatch ('^' + [regex]::Escape($ApplicationId) + '(?::[A-Za-z0-9_.]+)?$')) {
    throw 'ProcessName solo puede ser ApplicationId o uno de sus procesos :nombre.'
}

$sdkRoots = @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME)
if ($env:LOCALAPPDATA) { $sdkRoots += Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
$sdkRoots = @($sdkRoots | Where-Object { $_ -and (Test-Path -LiteralPath $_ -PathType Container) } | Select-Object -Unique)
if (-not $AdbPath) {
    foreach ($sdkRoot in $sdkRoots) {
        $candidate = Join-Path $sdkRoot 'platform-tools/adb.exe'
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { $AdbPath = $candidate; break }
    }
    if (-not $AdbPath) { $AdbPath = (Get-Command adb -ErrorAction SilentlyContinue).Source }
}
if (-not $AdbPath) { throw 'No se encuentra ADB; indica -AdbPath.' }
$AdbPath = (Resolve-Path -LiteralPath $AdbPath).Path

if (-not $Aapt2Path) {
    foreach ($sdkRoot in $sdkRoots) {
        $buildToolsRoot = Join-Path $sdkRoot 'build-tools'
        if (-not (Test-Path -LiteralPath $buildToolsRoot -PathType Container)) { continue }
        $buildToolDirs = Get-ChildItem -LiteralPath $buildToolsRoot -Directory |
            Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
            Sort-Object { [version]$_.Name } -Descending
        foreach ($buildToolDir in $buildToolDirs) {
            $candidate = Join-Path $buildToolDir.FullName 'aapt2.exe'
            if (Test-Path -LiteralPath $candidate -PathType Leaf) { $Aapt2Path = $candidate; break }
        }
        if ($Aapt2Path) { break }
    }
    if (-not $Aapt2Path) { $Aapt2Path = (Get-Command aapt2 -ErrorAction SilentlyContinue).Source }
}
if (-not $Aapt2Path) { throw 'No se encuentra aapt2 para verificar el paquete; indica -Aapt2Path.' }
$Aapt2Path = (Resolve-Path -LiteralPath $Aapt2Path).Path
$metadata = @(& $Aapt2Path dump badging $resolvedApk 2>&1 | ForEach-Object { "$_" })
if ($LASTEXITCODE -ne 0) { throw 'aapt2 no ha podido leer el manifest de la APK.' }
$declaredPackage = $null
foreach ($line in $metadata) {
    if ($line -match "^package: name='([^']+)'") { $declaredPackage = $Matches[1]; break }
}
if ($declaredPackage -cne $ApplicationId) {
    throw 'El applicationId del manifest no coincide con ApplicationId; no se instala la APK.'
}
if (-not $PSCmdlet.ShouldProcess($ApplicationId, 'Instalar APK con -r, iniciar el componente explicito y capturar logcat por PID')) {
    return
}

$runName = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ') + '-' + [Guid]::NewGuid().ToString('N').Substring(0, 8)
$relativeRun = '.local/android-tests/' + $runName
$runDirectory = Join-Path $projectRoot $relativeRun
New-Item -ItemType Directory -Path $runDirectory -Force | Out-Null

function Invoke-AdbQuery {
    param([string[]]$Arguments, [string]$LogName, [switch]$AllowFailure)
    $lines = @(& $AdbPath @Arguments 2>&1 | ForEach-Object { "$_" })
    $exitCode = $LASTEXITCODE
    $lines | Set-Content -LiteralPath (Join-Path $runDirectory $LogName) -Encoding utf8
    if ($exitCode -ne 0 -and -not $AllowFailure) {
        throw "ADB fallo. Consulta el registro privado $relativeRun/$LogName."
    }
    [pscustomobject]@{ ExitCode = $exitCode; Lines = $lines; Text = ($lines -join "`n") }
}

$connection = Invoke-AdbQuery -Arguments @('get-state') -LogName 'connection.txt'
if ($connection.Text.Trim() -cne 'device') { throw 'Se necesita exactamente un dispositivo autorizado.' }
$apkHash = (Get-FileHash -LiteralPath $resolvedApk -Algorithm SHA256).Hash.ToLowerInvariant()
$startedUtc = [DateTime]::UtcNow.ToString('o')
$null = Invoke-AdbQuery -Arguments @('install', '-r', $resolvedApk) -LogName 'install.txt'
$launch = Invoke-AdbQuery -Arguments @('shell', 'am', 'start', '-W', '-n', $Component) -LogName 'launch.txt'
if ($launch.Text -match '(?m)^Error:' -or $launch.Text -notmatch '(?m)^Status:\s*ok\s*$') {
    throw "No se confirmo el arranque de la Activity. Consulta $relativeRun/launch.txt."
}
$activityStarted = $null
foreach ($line in $launch.Lines) {
    if ($line -match '^Activity:\s*(.+)$') { $activityStarted = $Matches[1].Trim(); break }
}

$androidProcessId = $null
for ($attempt = 0; $attempt -lt 20; $attempt++) {
    $processQuery = Invoke-AdbQuery -Arguments @('shell', 'pidof', '-s', $ProcessName) -LogName 'pid-start.txt' -AllowFailure
    if ($processQuery.ExitCode -eq 0 -and $processQuery.Text.Trim() -match '^\d+$') {
        $androidProcessId = [int]$processQuery.Text.Trim()
        break
    }
    Start-Sleep -Milliseconds 250
}
if (-not $androidProcessId) {
    throw "No se encontro el proceso solicitado tras arrancar. Consulta $relativeRun; no se capturaron logs de otras apps."
}

Start-Sleep -Seconds $CaptureSeconds
$capture = Invoke-AdbQuery -Arguments @('logcat', '-d', "--pid=$androidProcessId", '-v', 'threadtime') -LogName 'logcat-pid.txt' -AllowFailure
$endQuery = Invoke-AdbQuery -Arguments @('shell', 'pidof', '-s', $ProcessName) -LogName 'pid-end.txt' -AllowFailure
$sameProcessAlive = $endQuery.ExitCode -eq 0 -and $endQuery.Text.Trim() -ceq "$androidProcessId"
$report = [ordered]@{
    schemaVersion = 1
    sourceCommit = $SourceCommit
    apkSha256 = $apkHash
    applicationId = $ApplicationId
    requestedComponent = $Component
    reportedActivity = $activityStarted
    processName = $ProcessName
    androidProcessId = $androidProcessId
    startedUtc = $startedUtc
    capturedUntilUtc = [DateTime]::UtcNow.ToString('o')
    captureSeconds = $CaptureSeconds
    sameProcessAliveAtEnd = $sameProcessAlive
    logcatExitCode = $capture.ExitCode
    runtimeExecutionValidated = $false
    scope = 'Instalacion y arranque de Activity; no acredita juego cargado ni jugabilidad.'
}
$report | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runDirectory 'report.json') -Encoding utf8
Write-Output "APK SHA-256: $apkHash"
Write-Output "Activity informada: $activityStarted"
Write-Output "PID Android: $androidProcessId; mismo proceso vivo al terminar: $sameProcessAlive"
Write-Output "Evidencia privada: $relativeRun/report.json y logcat-pid.txt"
Write-Output 'Esta prueba de Activity/PID no acredita el motor; validar aparte el resultado de runtime-smoke.'
if ($capture.ExitCode -ne 0) { throw 'Fallo la captura logcat; consulta los registros privados.' }
if (-not $sameProcessAlive) { throw 'El proceso termino o cambio durante la observacion; consulta los registros privados.' }
