# SPDX-License-Identifier: GPL-3.0-only
<#
.SYNOPSIS
Banco de capturas: abre cada vista del panel de la build de diagnóstico y captura las dos pantallas.
.DESCRIPTION
Necesita el juego abierto en la Thor (o en otro dispositivo de dos pantallas) con una partida cargada,
el panel abierto y la build de diagnóstico (io.github.adrigm.indigo.diagnostic), que es la única que
atiende al banco. Las órdenes llegan con «am broadcast» y solo las acepta un emisor con el permiso
DUMP (la shell de adb), nunca otra app.

El banco solo cambia de vista y pulsa teclas de navegación dentro del resumen, la tarjeta, la Pokédex y
las reglas; el panel no le deja pulsar nada en Inicio, Equipo, Mapa ni Bolsa. No usa objetos, no cambia
el orden del equipo, no vuela y no guarda. Aun así, haz una copia de tus partidas antes de usarlo.

Las capturas se guardan en .local/bench/<fecha>/ (excluido de Git). La pantalla de abajo puede mostrar
datos de la cuenta si el panel está cerrado: revisa las capturas antes de compartirlas.

Funciona con Windows PowerShell 5.1 y con PowerShell 7.
.PARAMETER Themes
Temas del panel que se recorren, en orden (anil, nitido, moderno, retro). Cada tema se aplica solo
mientras dura el banco, sin guardarse: al volver al juego se usa el elegido en Ajustes. Los datos,
la tarjeta y la Pokédex conservan el aspecto de Añil en todos los temas, así que solo se capturan
con el primero. Si se omite, se captura el tema actual.
.PARAMETER Displays
Identificadores de pantalla para «screencap -d», en el orden arriba,abajo. Si se omite, se toman
de «dumpsys SurfaceFlinger --display-id» por orden de pantalla HWC.
.EXAMPLE
powershell -File tools/bench-screens.ps1
.EXAMPLE
powershell -File tools/bench-screens.ps1 -Displays 0,4 -SettleMilliseconds 2000
.EXAMPLE
powershell -File tools/bench-screens.ps1 -Themes anil,nitido,moderno,retro
#>
[CmdletBinding()]
param(
    [string]$AdbPath = 'adb',
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$')]
    [string]$ApplicationId = 'io.github.adrigm.indigo.diagnostic',
    [string[]]$Displays,
    [ValidateSet('anil', 'nitido', 'moderno', 'retro')]
    [string[]]$Themes,
    [ValidateRange(300, 10000)]
    [int]$SettleMilliseconds = 1500,
    [string]$OutputDirectory
)

$ErrorActionPreference = 'Stop'
# Redirected output keeps its accents in Windows PowerShell too.
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }
$projectRoot = Split-Path -Parent $PSScriptRoot
if (-not $OutputDirectory) {
    $OutputDirectory = Join-Path $projectRoot ('.local/bench/' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
}
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null

# The arguments travel as one array: written loose, PowerShell would take "-d" or "-s" as its own.
function Invoke-Adb {
    param([string[]]$Arguments)
    # Windows PowerShell turns redirected stderr into errors that 'Stop' would raise.
    $ErrorActionPreference = 'Continue'
    $output = & $AdbPath @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw ('adb ' + ($Arguments -join ' ') + ' falló: ' + ($output | Out-String)) }
    return $output
}

# The game has to be running: the bench only drives a panel that is already open.
# pidof ends with 1 when nothing matches, so its answer is read without Invoke-Adb.
$ErrorActionPreference = 'Continue'
$processes = & $AdbPath shell pidof $ApplicationId 2>&1
$found = $LASTEXITCODE -eq 0 -and ($processes | Out-String).Trim()
$ErrorActionPreference = 'Stop'
if (-not $found) { throw "$ApplicationId no está en marcha. Abre el juego y el panel." }
# Device time, so that the log covers this run only, without clearing it.
$logStart = (Invoke-Adb @('shell', "date '+%m-%d %H:%M:%S.000'") | Out-String).Trim()

if (-not $Displays -or $Displays.Count -lt 2) {
    $listing = Invoke-Adb @('shell', 'dumpsys', 'SurfaceFlinger', '--display-id')
    $found = @()
    foreach ($line in $listing) {
        if ("$line" -match '^Display (\d+) \(HWC display (\d+)\)') {
            $found += [pscustomobject]@{ Id = $Matches[1]; Order = [int]$Matches[2] }
        }
    }
    $found = @($found | Sort-Object Order)
    if ($found.Count -lt 2) { throw 'No se encontraron dos pantallas. Indica -Displays arriba,abajo.' }
    $Displays = @($found[0].Id, $found[1].Id)
}
$names = @('arriba', 'abajo')

function Send-Bench {
    param([string]$View, [string]$Key, [string]$Focus, [string]$Theme)
    $arguments = @('shell', 'am', 'broadcast', '-a', 'io.github.adrigm.indigo.BENCH', '-p', $ApplicationId)
    if ($Theme) { $arguments += @('--es', 'theme', $Theme) }
    if ($Focus) { $arguments += @('--es', 'focus', $Focus) }
    if ($View) { $arguments += @('--es', 'view', $View) }
    if ($Key) { $arguments += @('--es', 'key', $Key) }
    Invoke-Adb $arguments | Out-Null
    Start-Sleep -Milliseconds $SettleMilliseconds
}

$script:step = 0
function Save-Screens {
    param([string]$Label)
    $script:step++
    for ($i = 0; $i -lt 2; $i++) {
        $file = Join-Path $OutputDirectory ('{0:D2}-{1}-{2}.png' -f $script:step, $Label, $names[$i])
        # exec-out keeps the PNG bytes intact; cmd /c writes them as they come.
        cmd /c "`"$AdbPath`" exec-out screencap -d $($Displays[$i]) -p > `"$file`""
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $file) -or (Get-Item -LiteralPath $file).Length -lt 100) {
            Write-Warning "No se pudo capturar $Label en la pantalla $($names[$i])."
        }
    }
    Write-Host ('{0:D2} {1}' -f $script:step, $Label)
}

# Each step: a view, then the navigation keys pressed inside it, then the capture.
# Game = the view copies one of the game's screens and looks the same in every theme.
$plan = @(
    @{ Label = 'inicio'; View = 'home' },
    @{ Label = 'equipo'; View = 'team' },
    @{ Label = 'datos-informacion'; View = 'summary:0'; Game = $true },
    @{ Label = 'datos-notas'; Key = 'DPAD_RIGHT'; Game = $true },
    @{ Label = 'datos-estadisticas'; Key = 'DPAD_RIGHT'; Game = $true },
    @{ Label = 'datos-ev-iv'; Key = 'DPAD_RIGHT'; Game = $true },
    @{ Label = 'datos-movimientos'; Key = 'DPAD_RIGHT'; Game = $true },
    @{ Label = 'datos-movimiento'; Key = 'BUTTON_A'; Game = $true },
    @{ Label = 'tarjeta'; View = 'card'; Game = $true },
    @{ Label = 'tarjeta-dorso'; Key = 'BUTTON_A'; Game = $true },
    @{ Label = 'pokedex'; View = 'dex'; Game = $true },
    @{ Label = 'pokedex-2'; Key = 'BUTTON_A'; Game = $true },
    @{ Label = 'pokedex-3'; Key = 'BUTTON_A'; Game = $true },
    @{ Label = 'mapa'; View = 'map' },
    @{ Label = 'bolsa'; View = 'bag' },
    @{ Label = 'reglas'; View = 'rules' },
    @{ Label = 'inicio-final'; View = 'home' }
)

$rounds = if ($Themes) { $Themes } else { @('') }
$first = $true
Send-Bench -Focus 'panel'
foreach ($theme in $rounds) {
    if ($theme) { Send-Bench -Theme $theme }
    foreach ($entry in $plan) {
        if ($entry.Game -and -not $first) { continue }
        Send-Bench -View $entry.View -Key $entry.Key
        $label = if ($theme) { $theme + '-' + $entry.Label } else { $entry.Label }
        Save-Screens -Label $label
    }
    $first = $false
}
Send-Bench -Focus 'game'

$log = Invoke-Adb @('logcat', '-d', '-t', $logStart, '-s', 'IndigoDisplays:I')
$log | Select-String -Pattern 'bench |rejected|error' | Out-File -Encoding utf8 (Join-Path $OutputDirectory 'logcat.txt')
Write-Host "Capturas en $OutputDirectory"
