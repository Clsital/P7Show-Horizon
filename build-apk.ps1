param([string]$OutDir = '')
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $gradlew = Join-Path $PSScriptRoot 'gradlew.bat'
    if (!(Test-Path $gradlew)) { throw 'Missing gradlew.bat' }

    & $gradlew assembleRelease
    if ($LASTEXITCODE) { throw "Gradle assembleRelease failed ($LASTEXITCODE)" }

    $unsignedApk = 'app\build\outputs\apk\release\app-release-unsigned.apk'
    $signedApk = 'app\build\outputs\apk\release\app-release.apk'
    $srcApk = if (Test-Path $signedApk) { $signedApk } elseif (Test-Path $unsignedApk) { $unsignedApk } else { throw 'Release APK not found' }

    $apkName = 'P7Show-Horizon-2.4.1.apk'
    if ([string]::IsNullOrWhiteSpace($OutDir)) {
        $localOutFile = Join-Path $PSScriptRoot 'apk-out.local'
        if (Test-Path -LiteralPath $localOutFile) {
            $firstLine = Get-Content -LiteralPath $localOutFile -Encoding UTF8 | Where-Object { -not [string]::IsNullOrWhiteSpace($_) } | Select-Object -First 1
            if ($firstLine) { $OutDir = $firstLine.Trim() }
        }
    }
    if ([string]::IsNullOrWhiteSpace($OutDir)) { $OutDir = 'dist' }

    New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
    $outApk = Join-Path $OutDir $apkName
    Copy-Item -LiteralPath $srcApk -Destination $outApk -Force

    if ($env:JAVA_HOME -and $env:ANDROID_HOME -and (Test-Path "$env:ANDROID_HOME\build-tools")) {
        $bt = Get-ChildItem "$env:ANDROID_HOME\build-tools" -Directory | Where-Object Name -Match '^\d+\.\d+\.\d+$' | Sort-Object {[version]$_.Name} -Descending | Select-Object -First 1 -ExpandProperty FullName
        if ($bt -and (Test-Path "$bt\lib\apksigner.jar")) {
            & "$env:JAVA_HOME\bin\java.exe" -jar "$bt\lib\apksigner.jar" verify --verbose --print-certs $outApk
            if ($LASTEXITCODE) { throw "apksigner verify failed ($LASTEXITCODE)" }
        }
    }

    Get-FileHash $outApk | Format-List
} finally {
    Pop-Location
}
