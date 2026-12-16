param([string]$Jdk = $env:JAVA_HOME, [string]$Python)
$ErrorActionPreference = 'Stop'
if ($Jdk) { $env:JAVA_HOME = $Jdk }
if (-not $env:COOGLE_SIGNING_PROPERTIES) { throw 'Set COOGLE_SIGNING_PROPERTIES for release builds' }
Push-Location $PSScriptRoot
try {
    if (-not $env:ANDROID_HOME -and (Test-Path -LiteralPath local.properties)) {
        $env:ANDROID_HOME = (ConvertFrom-StringData (Get-Content -Raw local.properties)).'sdk.dir'
    }
    if (-not $env:JAVA_HOME) { $env:JAVA_HOME = Split-Path (Split-Path (Get-Command java).Source) }
    if (-not $Python) {
        $Python = if (Get-Command uv -ErrorAction SilentlyContinue) { uv python find --offline 3 } else { 'python' }
        if (-not $Python) { $Python = 'python' }
    }
    & $Python -B companion/build_combined.py --embed
    if ($LASTEXITCODE -ne 0) { throw 'Companion build failed' }
    & ./gradlew.bat :app:assembleRelease --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Gradle build failed' }
    $signer = Join-Path $env:ANDROID_HOME 'build-tools/36.0.0/lib/apksigner.jar'
    $certificate = & "$env:JAVA_HOME/bin/java.exe" -jar $signer verify --print-certs app/build/outputs/apk/release/app-release.apk
    if ($LASTEXITCODE -ne 0 -or $certificate -notcontains 'Signer #1 certificate SHA-256 digest: 2358e72f28f932c27ea1e2ce7a47fcd15a5cb88fae4e7d3510e895cf0652097b') {
        throw 'Release certificate mismatch'
    }
    & $Python -B companion/build_combined.py --verify-apk app/build/outputs/apk/release/app-release.apk
    if ($LASTEXITCODE -ne 0) { throw 'Packaged companion verification failed' }
} finally { Pop-Location }
Write-Output (Join-Path $PSScriptRoot 'app/build/outputs/apk/release/app-release.apk')
