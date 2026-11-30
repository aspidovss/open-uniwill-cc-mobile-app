#Requires -Version 5.1
[CmdletBinding()]
param(
    [string]$JdkPath = $env:JAVA_HOME,
    [string]$SdkPath = $env:ANDROID_HOME,
    [string]$KeyStore = (Join-Path $env:USERPROFILE 'open-uniwill-cc-mobile-release.p12'),
    [string]$KeyAlias = 'controlcenter',
    [string]$BuildToolsVersion = '34.0.0',
    [string]$OutputDirectory = (Join-Path $PSScriptRoot 'app\build\outputs\apk\release'),
    [switch]$CreateKey
)

$ErrorActionPreference = 'Stop'

if (-not $JdkPath) { throw 'Set JAVA_HOME or pass -JdkPath with the path to JDK 17.' }
if (-not $SdkPath) { $SdkPath = $env:ANDROID_SDK_ROOT }
if (-not $SdkPath) { throw 'Set ANDROID_HOME or pass -SdkPath with the path to the Android SDK.' }

$JdkPath = (Resolve-Path -LiteralPath $JdkPath).Path
$SdkPath = (Resolve-Path -LiteralPath $SdkPath).Path
$KeyStore = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($KeyStore)
$OutputDirectory = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
$keytool = Join-Path $JdkPath 'bin\keytool.exe'
$apksigner = Join-Path $SdkPath "build-tools\$BuildToolsVersion\apksigner.bat"
foreach ($tool in @($keytool, $apksigner)) {
    if (-not (Test-Path -LiteralPath $tool -PathType Leaf)) { throw "Tool not found: $tool" }
}
if (-not (Test-Path -LiteralPath $KeyStore -PathType Leaf) -and -not $CreateKey) {
    throw "Keystore not found: $KeyStore. Pass -CreateKey only to create a new signing key."
}

$previousJavaHome = $env:JAVA_HOME
$previousAndroidHome = $env:ANDROID_HOME
$previousSdkRoot = $env:ANDROID_SDK_ROOT
$stagedApk = $null
Push-Location -LiteralPath $PSScriptRoot
try {
    $env:JAVA_HOME = $JdkPath
    $env:ANDROID_HOME = $SdkPath
    $env:ANDROID_SDK_ROOT = $SdkPath

    & .\gradlew.bat :app:assembleRelease --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed (exit code $LASTEXITCODE)." }

    $buildDirectory = Join-Path $PSScriptRoot 'app\build\outputs\apk\release'
    $metadata = Get-Content -LiteralPath (Join-Path $buildDirectory 'output-metadata.json') -Raw | ConvertFrom-Json
    $outputs = @($metadata.elements)
    if ($metadata.variantName -ne 'release' -or $outputs.Count -ne 1 -or $outputs[0].type -ne 'SINGLE') {
        throw 'Expected one universal release APK in the Gradle metadata.'
    }
    $version = $outputs[0].versionName
    if ($version -notmatch '^[0-9A-Za-z][0-9A-Za-z._+-]*$') { throw 'Invalid versionName in the Gradle metadata.' }
    $unsignedApk = Join-Path $buildDirectory $outputs[0].outputFile
    if (-not (Test-Path -LiteralPath $unsignedApk -PathType Leaf)) { throw "APK not found: $unsignedApk" }

    if (-not (Test-Path -LiteralPath $KeyStore -PathType Leaf)) {
        $keyArguments = @(
            '-genkeypair', '-keystore', $KeyStore, '-storetype', 'PKCS12', '-alias', $KeyAlias,
            '-keyalg', 'RSA', '-keysize', '3072', '-validity', '10000', '-dname', 'CN=Open Uniwill Control Center Mobile'
        )
        & $keytool @keyArguments
        if ($LASTEXITCODE -ne 0) { throw "Key creation failed (exit code $LASTEXITCODE)." }
    }

    [System.IO.Directory]::CreateDirectory($OutputDirectory) | Out-Null
    $apk = Join-Path $OutputDirectory "ControlCenter-$version.apk"
    $stagedApk = Join-Path $OutputDirectory ('.signing-' + [guid]::NewGuid().ToString('N') + '.apk')
    & $apksigner sign --ks $KeyStore --ks-key-alias $KeyAlias --v4-signing-enabled false --out $stagedApk $unsignedApk
    if ($LASTEXITCODE -ne 0) { throw "APK signing failed (exit code $LASTEXITCODE)." }
    & $apksigner verify --verbose $stagedApk
    if ($LASTEXITCODE -ne 0) { throw "APK signature verification failed (exit code $LASTEXITCODE)." }
    Move-Item -LiteralPath $stagedApk -Destination $apk -Force
    Write-Host "Release $version (versionCode $($outputs[0].versionCode))"
    Write-Host "Signed APK: $apk"
    Write-Host "SHA-256: $((Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash)"
} finally {
    if ($stagedApk -and (Test-Path -LiteralPath $stagedApk)) {
        Remove-Item -LiteralPath $stagedApk -Force
    }
    Pop-Location
    $env:JAVA_HOME = $previousJavaHome
    $env:ANDROID_HOME = $previousAndroidHome
    $env:ANDROID_SDK_ROOT = $previousSdkRoot
}
