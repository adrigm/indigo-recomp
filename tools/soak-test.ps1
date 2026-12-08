# SPDX-License-Identifier: GPL-3.0-only
<#
.SYNOPSIS
Prueba larga: mantiene el juego y el panel en marcha y mide fps, temperatura y memoria a intervalos.
.DESCRIPTION
Necesita el juego abierto en la Thor con una partida cargada, el panel abierto y la build de diagnóstico
(io.github.adrigm.indigo.diagnostic), que es la única que atiende al banco de vistas. Cada ciclo recorre
las vistas del panel como tools/bench-screens.ps1 (Inicio, Equipo, el resumen, la tarjeta, la Pokédex,
el Mapa, la Bolsa y las reglas) y devuelve el mando al juego. El banco no usa objetos, no cambia el
orden del equipo, no vuela y no guarda.

Cada muestra anota en samples.csv los fps del juego (SurfaceFlinger, capa del juego), la temperatura más
alta de la CPU y la de la batería (thermalservice y battery), el estado térmico, la memoria PSS del
proceso del juego (donde vive también el panel), la batería y si la pantalla sigue encendida. Al final
escribe summary.txt y errors.txt con los errores del proceso del juego en logcat desde el inicio.
No cambia ajustes del dispositivo: si la pantalla se apaga, la muestra lo dice.

Los resultados van a .local/soak/<fecha>/ (excluido de Git).

Funciona con Windows PowerShell 5.1 y con PowerShell 7.
.EXAMPLE
powershell -File tools/soak-test.ps1 -AdbPath C:\Android\platform-tools\adb.exe
.EXAMPLE
powershell -File tools/soak-test.ps1 -Minutes 10 -SampleMinutes 1
#>
[CmdletBinding()]
param(
    [string]$AdbPath = 'adb',
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$')]
    [string]$ApplicationId = 'io.github.adrigm.indigo.diagnostic',
    [ValidateRange(1, 600)]
    [int]$Minutes = 120,
    [ValidateRange(1, 60)]
    [int]$SampleMinutes = 5,
    [ValidateRange(300, 10000)]
    [int]$SettleMilliseconds = 1500,
    [string]$OutputDirectory
)

$ErrorActionPreference = 'Stop'
# Redirected output keeps its accents and degree signs in Windows PowerShell too.
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }
$invariant = [Globalization.CultureInfo]::InvariantCulture

# Numbers with a decimal point, whatever the PC's language, so the CSV reads the same everywhere.
function Format-Number {
    param($Value, [string]$Format = '0.0')
    if ($null -eq $Value) { return $null }
    return ([double]$Value).ToString($Format, $invariant)
}
$projectRoot = Split-Path -Parent $PSScriptRoot
if (-not $OutputDirectory) {
    $OutputDirectory = Join-Path $projectRoot ('.local/soak/' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
}
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$gameProcess = "$ApplicationId`:game"

# The arguments travel as one array: written loose, PowerShell would take "-d" or "-s" as its own.
function Invoke-Adb {
    param([string[]]$Arguments)
    $ErrorActionPreference = 'Continue'
    $output = & $AdbPath @Arguments 2>&1
    if ($LASTEXITCODE -ne 0) { throw ('adb ' + ($Arguments -join ' ') + ' falló: ' + ($output | Out-String)) }
    return @($output | ForEach-Object { "$_" })
}

# pidof ends with 1 when nothing matches, so its answer is read without Invoke-Adb.
function Get-GamePid {
    $ErrorActionPreference = 'Continue'
    $found = (& $AdbPath shell pidof $gameProcess 2>&1 | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or -not $found) { return $null }
    return ($found -split '\s+')[0]
}

$gamePid = Get-GamePid
if (-not $gamePid) { throw "$gameProcess no está en marcha. Abre el juego y el panel." }
# Device time, so that logcat can be read from this moment on without clearing it.
$logStart = (Invoke-Adb @('shell', "date '+%m-%d %H:%M:%S.000'") | Out-String).Trim()

function Send-Bench {
    param([string]$View, [string]$Key, [string]$Focus)
    $arguments = @('shell', 'am', 'broadcast', '-a', 'io.github.adrigm.indigo.BENCH', '-p', $ApplicationId)
    if ($Focus) { $arguments += @('--es', 'focus', $Focus) }
    if ($View) { $arguments += @('--es', 'view', $View) }
    if ($Key) { $arguments += @('--es', 'key', $Key) }
    Invoke-Adb $arguments | Out-Null
    Start-Sleep -Milliseconds $SettleMilliseconds
}

$cycle = @(
    @{ View = 'home' },
    @{ View = 'team' },
    @{ View = 'summary:0' },
    @{ Key = 'DPAD_RIGHT' },
    @{ Key = 'DPAD_RIGHT' },
    @{ Key = 'DPAD_RIGHT' },
    @{ Key = 'DPAD_RIGHT' },
    @{ View = 'card' },
    @{ Key = 'BUTTON_A' },
    @{ View = 'dex' },
    @{ Key = 'BUTTON_A' },
    @{ View = 'map' },
    @{ View = 'bag' },
    @{ View = 'rules' },
    @{ View = 'home' }
)

# The game's frames arrive on the BLAST layer of the app's SurfaceView; the plain SurfaceView
# layer above it is only a container and reports no frames.
function Get-GameLayer {
    $fallback = $null
    foreach ($line in (Invoke-Adb @('shell', 'dumpsys', 'SurfaceFlinger', '--list'))) {
        $name = $line.Trim()
        if ($name.StartsWith('SurfaceView') -and $name.Contains($ApplicationId) -and -not $name.Contains('Background')) {
            if ($name.Contains('(BLAST)')) { return $name }
            if (-not $fallback) { $fallback = $name }
        }
    }
    return $fallback
}

# Frames per second over the last frames SurfaceFlinger kept for the layer (about two seconds at 60 Hz).
function Measure-Fps {
    $layer = Get-GameLayer
    if (-not $layer) { return $null }
    $lines = Invoke-Adb @('shell', 'dumpsys', 'SurfaceFlinger', '--latency', "'$layer'")
    $presented = @()
    foreach ($line in ($lines | Select-Object -Skip 1)) {
        $columns = $line.Trim() -split '\s+'
        if ($columns.Count -lt 3) { continue }
        $value = [decimal]0
        if (-not [decimal]::TryParse($columns[1], [ref]$value)) { continue }
        if ($value -le 0 -or $value -ge [decimal]9223372036854775807) { continue }
        $presented += $value
    }
    if ($presented.Count -lt 10) { return $null }
    $presented = @($presented | Sort-Object)
    $span = ($presented[-1] - $presented[0]) / 1000000000
    if ($span -le 0) { return $null }
    return [math]::Round(($presented.Count - 1) / $span, 1)
}

# The hottest CPU and skin sensors (thermal types 0 and 3) and the thermal status, 0 meaning none.
function Get-Temperatures {
    $cpu = $null
    $skin = $null
    $status = $null
    foreach ($line in (Invoke-Adb @('shell', 'dumpsys', 'thermalservice'))) {
        if ($null -eq $status -and $line -match 'Thermal Status:\s*(\d+)') { $status = [int]$Matches[1] }
        if ($line -match 'mValue=([0-9.]+), mType=(\d+),') {
            $value = [double]::Parse($Matches[1], $invariant)
            if ($Matches[2] -eq '0' -and ($null -eq $cpu -or $value -gt $cpu)) { $cpu = $value }
            if ($Matches[2] -eq '3' -and ($null -eq $skin -or $value -gt $skin)) { $skin = $value }
        }
    }
    # Without a thermal HAL (the Thor says «HAL Ready: false»), the kernel's CPU zones in m°C.
    if ($null -eq $cpu) {
        # No double quotes inside: Windows PowerShell 5.1 would not pass them on intact.
        $zones = Invoke-Adb @('shell', 'for z in /sys/class/thermal/thermal_zone*; do echo $(cat $z/type) $(cat $z/temp); done 2>/dev/null')
        foreach ($line in $zones) {
            if ($line -match '^(cpu\S*)\s+(-?\d+)\s*$') {
                $value = [double]$Matches[2]
                if ([math]::Abs($value) -gt 1000) { $value = $value / 1000 }
                if ($null -eq $cpu -or $value -gt $cpu) { $cpu = $value }
            }
        }
    }
    if ($null -eq $skin) {
        foreach ($line in (Invoke-Adb @('shell', 'dumpsys', 'hardware_properties'))) {
            if ($line -match 'Skin temperatures:\s*\[([^\]]*)\]') {
                foreach ($item in ($Matches[1] -split ',')) {
                    $value = 0.0
                    if ([double]::TryParse($item.Trim(), [Globalization.NumberStyles]::Float, $invariant, [ref]$value)) {
                        if ($null -eq $skin -or $value -gt $skin) { $skin = $value }
                    }
                }
            }
        }
    }
    $battery = $null
    $level = $null
    $powered = 'no'
    foreach ($line in (Invoke-Adb @('shell', 'dumpsys', 'battery'))) {
        if ($line -match '^\s*temperature:\s*(\d+)') { $battery = [double]$Matches[1] / 10 }
        if ($line -match '^\s*level:\s*(\d+)') { $level = [int]$Matches[1] }
        if ($line -match '^\s*(AC|USB|Wireless) powered:\s*true') { $powered = $Matches[1] }
    }
    return [pscustomobject]@{ Cpu = $cpu; Skin = $skin; Status = $status; Battery = $battery; Level = $level; Powered = $powered }
}

function Get-PssKb {
    param([string]$ProcessId)
    foreach ($line in (Invoke-Adb @('shell', 'dumpsys', 'meminfo', $ProcessId))) {
        if ($line -match 'TOTAL PSS:\s*(\d+)') { return [int]$Matches[1] }
        if ($line -match '^\s*TOTAL\s+(\d+)') { return [int]$Matches[1] }
    }
    return $null
}

function Get-Awake {
    foreach ($line in (Invoke-Adb @('shell', 'dumpsys', 'power'))) {
        if ($line -match 'mWakefulness=(\w+)') { return $Matches[1] }
    }
    return 'desconocido'
}

$samplesFile = Join-Path $OutputDirectory 'samples.csv'
$samples = New-Object System.Collections.ArrayList
$started = Get-Date
$deadline = $started.AddMinutes($Minutes)
$nextSample = $started
$cycles = 0
$restarted = $false

function Add-Sample {
    $now = Get-Date
    $currentPid = Get-GamePid
    if ($currentPid -ne $gamePid) { $script:restarted = $true }
    $temperatures = Get-Temperatures
    $sample = [pscustomobject]@{
        Minuto = Format-Number (($now - $started).TotalMinutes)
        Fps = Format-Number (Measure-Fps)
        CpuC = Format-Number $temperatures.Cpu
        CarcasaC = Format-Number $temperatures.Skin
        BateriaC = Format-Number $temperatures.Battery
        EstadoTermico = $temperatures.Status
        PssKb = if ($currentPid) { Get-PssKb $currentPid } else { $null }
        Bateria = $temperatures.Level
        Carga = $temperatures.Powered
        Pantalla = Get-Awake
        Ciclos = $script:cycles
        Proceso = if ($currentPid) { $currentPid } else { 'ninguno' }
    }
    [void]$samples.Add($sample)
    $sample | Export-Csv -LiteralPath $samplesFile -NoTypeInformation -Append -Encoding UTF8
    Write-Host ('{0,6} min  {1} fps  CPU {2} °C  batería {3} °C  PSS {4} kB  {5}' -f `
        $sample.Minuto, $sample.Fps, $sample.CpuC, $sample.BateriaC, $sample.PssKb, $sample.Pantalla)
}

while ((Get-Date) -lt $deadline) {
    if ((Get-Date) -ge $nextSample) {
        # Measured with the game in front, as it is played.
        Add-Sample
        $nextSample = $nextSample.AddMinutes($SampleMinutes)
        if (-not (Get-GamePid)) { break }
    }
    Send-Bench -Focus 'panel'
    foreach ($entry in $cycle) { Send-Bench -View $entry.View -Key $entry.Key }
    Send-Bench -Focus 'game'
    $cycles++
    $wait = [math]::Min(30, [math]::Max(0, ($nextSample - (Get-Date)).TotalSeconds))
    Start-Sleep -Seconds ([int]$wait)
}
Add-Sample

$errorsFile = Join-Path $OutputDirectory 'errors.txt'
$log = Invoke-Adb @('logcat', '-d', '-v', 'threadtime', '-t', $logStart)
$crashes = Invoke-Adb @('logcat', '-d', '-b', 'crash', '-v', 'threadtime', '-t', $logStart)
$pids = @($gamePid) + @($samples | ForEach-Object { $_.Proceso } | Where-Object { $_ -ne 'ninguno' }) | Select-Object -Unique
$errors = @($log | Where-Object {
    $columns = $_.Trim() -split '\s+'
    $columns.Count -gt 4 -and $pids -contains $columns[2] -and ($columns[4] -eq 'E' -or $columns[4] -eq 'F')
})
($errors + $crashes) | Out-File -LiteralPath $errorsFile -Encoding utf8

$fps = @($samples | Where-Object { $null -ne $_.Fps } | ForEach-Object { [double]$_.Fps })
$cpu = @($samples | Where-Object { $null -ne $_.CpuC } | ForEach-Object { [double]$_.CpuC })
$skin = @($samples | Where-Object { $null -ne $_.CarcasaC } | ForEach-Object { [double]$_.CarcasaC })
$battery = @($samples | Where-Object { $null -ne $_.BateriaC } | ForEach-Object { [double]$_.BateriaC })
$pss = @($samples | Where-Object { $null -ne $_.PssKb } | ForEach-Object { [int]$_.PssKb })
$asleep = @($samples | Where-Object { $_.Pantalla -ne 'Awake' }).Count
# First, highest and last value of a series, with a decimal point.
function Format-Range {
    param([double[]]$Values, [string]$Unit)
    $highest = ($Values | Measure-Object -Maximum).Maximum
    return 'inicio {0} {3}  máx {1} {3}  final {2} {3}' -f (Format-Number $Values[0]), (Format-Number $highest), (Format-Number $Values[-1]), $Unit
}
$summary = @(
    "Inicio: $($started.ToString('s'))  Fin: $((Get-Date).ToString('s'))  Muestras: $($samples.Count)  Ciclos de vistas: $cycles",
    $(if ($fps.Count) { 'Fps del juego: mín {0}  media {1}  máx {2}' -f (Format-Number ($fps | Measure-Object -Minimum).Minimum), (Format-Number ($fps | Measure-Object -Average).Average), (Format-Number ($fps | Measure-Object -Maximum).Maximum) } else { 'Fps del juego: sin medidas' }),
    $(if ($cpu.Count) { 'CPU: ' + (Format-Range $cpu '°C') } else { 'CPU: sin medidas' }),
    $(if ($skin.Count) { 'Carcasa: ' + (Format-Range $skin '°C') } else { 'Carcasa: sin sensor' }),
    $(if ($battery.Count) { 'Batería: ' + (Format-Range $battery '°C') } else { 'Batería: sin medidas' }),
    $(if ($pss.Count) { 'PSS del juego: inicio {0} kB  máx {1} kB  final {2} kB' -f $pss[0], ($pss | Measure-Object -Maximum).Maximum, $pss[-1] } else { 'PSS: sin medidas' }),
    "Muestras con la pantalla apagada: $asleep",
    "El proceso del juego cambió o terminó: $(if ($restarted) { 'sí' } else { 'no' })",
    "Líneas de error del juego en logcat: $($errors.Count)  Líneas del búfer de fallos: $($crashes.Count)"
)
$summary | Out-File -LiteralPath (Join-Path $OutputDirectory 'summary.txt') -Encoding utf8
$summary | ForEach-Object { Write-Host $_ }
Write-Host "Resultados en $OutputDirectory"
