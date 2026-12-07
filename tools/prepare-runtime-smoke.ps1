# SPDX-License-Identifier: GPL-3.0-only
# Prepares only original diagnostic content in .local/. Does not use ADB.
#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidateRange(3, 120)][int]$DurationSeconds = 20,
    [ValidatePattern('^[a-zA-Z0-9._-]{1,64}$')][string]$RunId = 'manual',
    [switch]$RequireInput,
    [switch]$NoAudio,
    [ValidatePattern('^[a-zA-Z0-9._-]+$')][string]$OutputName = 'runtime-smoke'
)

$ErrorActionPreference = 'Stop'
if ($OutputName -in @('.', '..')) { throw 'OutputName must name a child of .local.' }
$projectRoot = Split-Path -Parent $PSScriptRoot
$source = Join-Path $projectRoot 'diagnostics/runtime-smoke'
$localRoot = [IO.Path]::GetFullPath((Join-Path $projectRoot '.local'))
$destination = [IO.Path]::GetFullPath((Join-Path $localRoot $OutputName))
if (-not $destination.StartsWith($localRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Diagnostic destination must be inside .local.'
}
New-Item -ItemType Directory -Path (Join-Path $destination 'Data') -Force | Out-Null
foreach ($name in @('Game.ini', 'mkxp.json', 'main.rb')) {
    Copy-Item -LiteralPath (Join-Path $source $name) -Destination (Join-Path $destination $name) -Force
}
$requireValue = if ($RequireInput) { 'true' } else { 'false' }
$audioValue = if ($NoAudio) { 'false' } else { 'true' }
$config = "duration_seconds=$DurationSeconds`nrun_id=$RunId`nrequire_input=$requireValue`nplay_audio=$audioValue`n"
[IO.File]::WriteAllText((Join-Path $destination 'smoke.conf'), $config, [Text.UTF8Encoding]::new($false))

# Ruby Marshal 4.8 for [[1, 'Indigo Runtime Smoke', Zlib.deflate(main.rb)]].
# This deliberately encodes only the arrays, positive integers and byte strings
# required by the original fixture. It neither loads nor evaluates game files.
function Write-MarshalInteger([IO.BinaryWriter]$Writer, [int]$Value) {
    if ($Value -lt 0) { throw 'Only positive Marshal lengths are supported.' }
    if ($Value -eq 0) { $Writer.Write([byte]0); return }
    if ($Value -lt 123) { $Writer.Write([byte]($Value + 5)); return }
    $remaining = [uint32]$Value
    $bytes = [Collections.Generic.List[byte]]::new()
    while ($remaining -gt 0) {
        $bytes.Add([byte]($remaining -band 255))
        $remaining = $remaining -shr 8
    }
    $Writer.Write([byte]$bytes.Count)
    $Writer.Write($bytes.ToArray())
}
function Write-MarshalBytes([IO.BinaryWriter]$Writer, [byte[]]$Bytes) {
    $Writer.Write([byte]34)
    Write-MarshalInteger $Writer $Bytes.Length
    $Writer.Write($Bytes)
}

$scriptBytes = [IO.File]::ReadAllBytes((Join-Path $destination 'main.rb'))
$compressed = [IO.MemoryStream]::new()
$zlib = [IO.Compression.ZLibStream]::new($compressed, [IO.Compression.CompressionLevel]::Optimal, $true)
try { $zlib.Write($scriptBytes, 0, $scriptBytes.Length) } finally { $zlib.Dispose() }
$marshal = [IO.MemoryStream]::new()
$writer = [IO.BinaryWriter]::new($marshal)
try {
    $writer.Write([byte[]]@(4, 8, 91))
    Write-MarshalInteger $writer 1
    $writer.Write([byte]91)
    Write-MarshalInteger $writer 3
    $writer.Write([byte]105)
    Write-MarshalInteger $writer 1
    Write-MarshalBytes $writer ([Text.Encoding]::UTF8.GetBytes('Indigo Runtime Smoke'))
    Write-MarshalBytes $writer $compressed.ToArray()
    $writer.Flush()
    [IO.File]::WriteAllBytes((Join-Path $destination 'Data/Scripts.rxdata'), $marshal.ToArray())
} finally {
    $writer.Dispose()
    $marshal.Dispose()
    $compressed.Dispose()
}

$manifest = [ordered]@{
    schema = 'indigo.runtime-smoke.fixture.v1'
    runId = $RunId
    durationSeconds = $DurationSeconds
    requireInput = [bool]$RequireInput
    playAudio = -not [bool]$NoAudio
    sourceSha256 = (Get-FileHash -LiteralPath (Join-Path $destination 'main.rb') -Algorithm SHA256).Hash.ToLowerInvariant()
    scriptsSha256 = (Get-FileHash -LiteralPath (Join-Path $destination 'Data/Scripts.rxdata') -Algorithm SHA256).Hash.ToLowerInvariant()
}
[IO.File]::WriteAllText((Join-Path $destination 'fixture-manifest.json'), ($manifest | ConvertTo-Json) + "`n", [Text.UTF8Encoding]::new($false))
Write-Output "Original RGSS1 fixture prepared in .local/$OutputName ($DurationSeconds seconds, run $RunId)."
Write-Output 'No APK installed, no device accessed, no game content copied.'
