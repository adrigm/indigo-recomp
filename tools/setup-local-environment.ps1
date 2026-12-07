# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_-]{0,40}$')]
    [string]$DistroName = 'IndigoBuild',
    [switch]$DownloadOnly,
    [switch]$SkipBootstrap
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$environmentLock = Get-Content -LiteralPath (Join-Path $projectRoot 'environment.lock.json') -Raw | ConvertFrom-Json
if ($environmentLock.githubActions -ne $false) { throw 'El entorno debe conservar la compilacion local sin Actions.' }
$rootfs = $environmentLock.linuxRootfs
if ($rootfs.sha256 -notmatch '^[a-f0-9]{64}$' -or $rootfs.fileName -notmatch '^ubuntu-base-[0-9.]+-base-amd64\.tar\.gz$') {
    throw 'Revisar el lock de la imagen Linux.'
}
$downloadRoot = Join-Path $projectRoot '.local/downloads'
New-Item -ItemType Directory -Path $downloadRoot -Force | Out-Null
$archivePath = Join-Path $downloadRoot $rootfs.fileName
if (-not (Test-Path -LiteralPath $archivePath -PathType Leaf)) {
    Invoke-WebRequest -Uri $rootfs.url -OutFile $archivePath
}
if ((Get-FileHash -LiteralPath $archivePath -Algorithm SHA256).Hash.ToLowerInvariant() -ne $rootfs.sha256) {
    throw 'La imagen Ubuntu no coincide con su SHA-256 fijado. No se importa.'
}
Write-Output "Imagen Linux verificada: $($rootfs.distribution)."
if ($DownloadOnly) { return }

if (-not (Get-Command wsl.exe -ErrorAction SilentlyContinue)) {
    throw 'Falta WSL. Instala Microsoft.WSL y habilita VirtualMachinePlatform; consulta docs/LOCAL-BUILDS.md.'
}
$wslVersion = (& wsl.exe --version 2>&1 | Out-String).Replace([string][char]0, '')
if ($LASTEXITCODE -ne 0) { throw 'WSL no esta instalado correctamente. Consulta docs/LOCAL-BUILDS.md.' }
$distroOutput = (& wsl.exe --list --quiet 2>&1 | Out-String).Replace([string][char]0, '')
if ($LASTEXITCODE -ne 0) { throw 'WSL no ha podido enumerar las distribuciones. Revisa el servicio y el reinicio pendiente; no se intentara importar.' }
$distroNames = @($distroOutput -split '\r?\n' | ForEach-Object { $_.Trim() } | Where-Object { $_ })
if ($distroNames -notcontains $DistroName) {
    $distroDirectory = Join-Path $projectRoot ('.local/wsl/' + $DistroName)
    if ((Test-Path -LiteralPath $distroDirectory) -and @(Get-ChildItem -LiteralPath $distroDirectory -Force).Count -gt 0) {
        throw 'El directorio Linux contiene datos pero la distribucion no esta registrada. Revisar sin borrar su contenido.'
    }
    New-Item -ItemType Directory -Path $distroDirectory -Force | Out-Null
    $importOutput = (& wsl.exe --import $DistroName $distroDirectory $archivePath --version 2 2>&1 | Out-String).Replace([string][char]0, '')
    if ($LASTEXITCODE -ne 0) {
        $setupLogRoot = Join-Path $projectRoot '.local/setup'
        New-Item -ItemType Directory -Path $setupLogRoot -Force | Out-Null
        $importOutput | Set-Content -LiteralPath (Join-Path $setupLogRoot 'wsl-import.log') -Encoding utf8
        throw 'WSL2 no ha podido importar Ubuntu. Si acabas de habilitar VirtualMachinePlatform, reinicia Windows y repite. Detalle privado: .local/setup/wsl-import.log.'
    }
}

& wsl.exe --distribution $DistroName --user root --exec /bin/true
if ($LASTEXITCODE -ne 0) { throw 'La distribucion WSL2 no puede arrancar. Revisa el reinicio pendiente de Windows y la virtualizacion.' }
if ($SkipBootstrap) { Write-Output "Distribucion local preparada: $DistroName."; return }

if ($projectRoot -notmatch '^([A-Za-z]):\\') { throw 'Se requiere una ruta Windows local con letra de unidad.' }
$linuxProjectRoot = '/mnt/' + $Matches[1].ToLowerInvariant() + '/' + $projectRoot.Substring(3).Replace('\', '/')
$bootstrapScript = $linuxProjectRoot + '/tools/linux/bootstrap-runtime.sh'
& wsl.exe --distribution $DistroName --user root --exec /bin/bash $bootstrapScript $linuxProjectRoot
if ($LASTEXITCODE -ne 0) { throw 'Fallo el bootstrap Linux. Consulta los logs privados de .local/.' }
Write-Output 'Entorno local preparado. Compila con tools/build-runtime.ps1.'
