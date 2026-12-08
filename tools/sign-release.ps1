# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 5.1
[CmdletBinding(DefaultParameterSetName = 'Sign')]
param(
    [Parameter(ParameterSetName = 'Setup', Mandatory)][switch]$Initialize,
    [Parameter(ParameterSetName = 'Sign', Mandatory)][string]$UnsignedApk,
    [string]$SigningDirectory = (Join-Path $env:LOCALAPPDATA 'IndigoAndroid/signing'),
    [string]$JavaDirectory = 'C:/Program Files/Android/Android Studio/jbr',
    [string]$SdkDirectory = (Join-Path $env:LOCALAPPDATA 'Android/Sdk')
)

$ErrorActionPreference = 'Stop'

# Windows PowerShell turns a native tool's stderr into errors that 'Stop' would raise;
# each call is judged by its exit code instead.
function Invoke-Native([scriptblock]$Command) {
    $ErrorActionPreference = 'Continue'
    & $Command
}
$keyTool = Join-Path $JavaDirectory 'bin/keytool.exe'
$java = Join-Path $JavaDirectory 'bin/java.exe'
$apkSigner = Join-Path $SdkDirectory 'build-tools/36.0.0/lib/apksigner.jar'
$aapt = Join-Path $SdkDirectory 'build-tools/36.0.0/aapt.exe'
$project = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../project.json') -Raw | ConvertFrom-Json
$expected = $project.updates.signingCertificateSha256
$store = Join-Path $SigningDirectory 'indigo-release.p12'
$credential = Join-Path $SigningDirectory 'indigo-release.dpapi'
$alias = 'indigo-release'

if ($Initialize -and !(Test-Path -LiteralPath $store) -and !(Test-Path -LiteralPath $credential)) {
    if ($expected) { throw 'Recupera el almacén original. Este proyecto ya tiene un certificado de distribución fijado.' }
    $null = New-Item -ItemType Directory -Force -Path $SigningDirectory
    $bytes = New-Object byte[] 32
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $random.GetBytes($bytes) } finally { $random.Dispose() }
    $secret = -join ($bytes | ForEach-Object { $_.ToString('X2') })
    try {
        $env:INDIGO_SIGN_PASSWORD = $secret
        $secure = ConvertTo-SecureString $secret -AsPlainText -Force
        ConvertFrom-SecureString $secure | Set-Content -LiteralPath $credential -NoNewline
        Invoke-Native { & $keyTool -genkeypair -storetype PKCS12 -keystore $store -alias $alias -storepass:env INDIGO_SIGN_PASSWORD `
            -keyalg RSA -keysize 3072 -validity 12000 -dname 'CN=Indigo Android Release' -noprompt }
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo crear el almacén de distribución.' }
    } finally {
        Remove-Item Env:INDIGO_SIGN_PASSWORD -ErrorAction SilentlyContinue
        $secret = $null
    }
}
if (!(Test-Path -LiteralPath $store -PathType Leaf) -or !(Test-Path -LiteralPath $credential -PathType Leaf)) {
    throw 'Faltan el almacén de distribución o su credencial protegida de Windows.'
}

$secure = Get-Content -LiteralPath $credential -Raw | ConvertTo-SecureString
$env:INDIGO_SIGN_PASSWORD = (New-Object System.Net.NetworkCredential('', $secure)).Password
try {
    $certFile = [IO.Path]::GetTempFileName()
    try {
        $null = Invoke-Native { & $keyTool -exportcert -alias $alias -keystore $store -storepass:env INDIGO_SIGN_PASSWORD -file $certFile 2>$null }
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo leer el certificado del almacén.' }
        $certificate = (Get-FileHash -LiteralPath $certFile -Algorithm SHA256).Hash.ToLowerInvariant()
    } finally {
        Remove-Item -LiteralPath $certFile
    }
    if ($expected -and $certificate -cne $expected) { throw 'El certificado difiere del fijado en project.json.' }
    if ($Initialize) {
        [pscustomobject]@{ signingCertificateSha256 = $certificate } | ConvertTo-Json -Compress
        return
    }
    if (!$expected) { throw 'Fija la huella pública del certificado en project.json antes de firmar.' }
    $unsigned = (Resolve-Path -LiteralPath $UnsignedApk).Path
    if (!$unsigned.EndsWith('-unsigned.apk', [StringComparison]::Ordinal)) { throw 'Selecciona la APK sin firmar generada por el build.' }
    $signed = $unsigned.Substring(0, $unsigned.Length - '-unsigned.apk'.Length) + '.apk'
    if (Test-Path -LiteralPath $signed) { throw 'Ya existe una APK firmada en la carpeta del artefacto.' }
    $badging = Invoke-Native { & $aapt dump badging $unsigned }
    if ($LASTEXITCODE -ne 0 -or -not ($badging -match "^package: name='$([regex]::Escape($project.application.id))'")) {
        throw 'El paquete no corresponde a la identidad de distribución.'
    }
    if ($badging -match '^application-debuggable' -or -not ($badging -match "^native-code: 'arm64-v8a'\s*$")) {
        throw 'Se requiere una APK ARM64 de distribución.'
    }
    $pending = $signed + '.pending'
    try {
        Invoke-Native { & $java -jar $apkSigner sign --ks $store --ks-key-alias $alias --ks-pass env:INDIGO_SIGN_PASSWORD --v4-signing-enabled false --out $pending $unsigned }
        if ($LASTEXITCODE -ne 0) { throw 'Falló la firma de la APK.' }
        $result = Invoke-Native { & $java -jar $apkSigner verify --print-certs $pending }
        if ($LASTEXITCODE -ne 0 -or $result -notcontains "Signer #1 certificate SHA-256 digest: $certificate") {
            throw 'Falló la verificación de la APK firmada.'
        }
        Move-Item -LiteralPath $pending -Destination $signed
    } finally {
        if (Test-Path -LiteralPath $pending) { Remove-Item -LiteralPath $pending }
    }
    [pscustomobject]@{ apk = $signed; signingCertificateSha256 = $certificate } | ConvertTo-Json -Compress
} finally {
    Remove-Item Env:INDIGO_SIGN_PASSWORD -ErrorAction SilentlyContinue
}
