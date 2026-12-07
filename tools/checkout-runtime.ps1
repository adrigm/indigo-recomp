# SPDX-License-Identifier: GPL-3.0-only
# Descarga codigo publico en una carpeta ignorada; no compila ni instala.
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$lock = Get-Content -LiteralPath (Join-Path $projectRoot 'runtime.lock.json') -Raw | ConvertFrom-Json
if ($lock.commit -notmatch '^[a-f0-9]{40}$') { throw 'Commit del runtime no valido.' }
if ($lock.repository -ne 'https://github.com/BookerRues9/mkxp-z-android-reworked.git') {
    throw 'Revisar el origen del runtime antes de descargarlo.'
}

$destination = Join-Path $projectRoot '.local/upstream/mkxp-z-android-reworked'
if (-not (Test-Path -LiteralPath $destination)) {
    New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
    & git clone --filter=blob:none $lock.repository $destination
    if ($LASTEXITCODE -ne 0) { throw 'Fallo la descarga del runtime.' }
}

$origin = & git -C $destination remote get-url origin
if ($LASTEXITCODE -ne 0 -or $origin -ne $lock.repository) { throw 'El destino no tiene el origen esperado.' }
$dirty = & git -C $destination status --porcelain
if ($LASTEXITCODE -ne 0) { throw 'No se pudo inspeccionar el checkout.' }
if ($dirty) { throw 'Hay cambios locales en el runtime. Conservalos antes de cambiar de commit.' }

& git -C $destination cat-file -e "$($lock.commit)^{commit}" 2>$null
if ($LASTEXITCODE -ne 0) {
    & git -C $destination fetch --depth 1 origin $lock.commit
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo obtener el commit fijado.' }
}
& git -C $destination checkout --detach $lock.commit
if ($LASTEXITCODE -ne 0) { throw 'No se pudo seleccionar el commit fijado.' }
$actual = & git -C $destination rev-parse HEAD
if ($LASTEXITCODE -ne 0 -or $actual -ne $lock.commit) { throw 'El commit final no coincide con el lock.' }
Write-Output "Runtime candidato preparado en .local/upstream/mkxp-z-android-reworked ($actual). No compilado."
