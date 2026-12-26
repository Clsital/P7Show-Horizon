$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
Push-Location $PSScriptRoot
try {
    $jdk = Join-Path $env:JAVA_HOME bin
    $bt = Get-ChildItem "$env:ANDROID_HOME\build-tools" -Directory | Where-Object Name -Match '^\d+\.\d+\.\d+$' | Sort-Object {[version]$_.Name} -Descending | Select-Object -First 1 -ExpandProperty FullName
    if (!$bt) { throw 'Install Android SDK Build Tools' }
    $key = 'build\debug.jks'
    if (!(Test-Path $key)) {
        New-Item -Type Directory -Force build | Out-Null
        & "$jdk\keytool.exe" -genkeypair -keystore $key -storepass android -keypass android -alias horizon -keyalg RSA -validity 10000 -dname 'CN=Android Debug'
        if ($LASTEXITCODE) { throw "Key generation failed" }
    }
    $base = '..\P7Show_v2.3.1.apk'
    $apk = 'dist\P7Show-Horizon-2.3.1.apk'
    $files = 'index.html','horizon.js','horizon.css','carplate.js','fonts/RCG-NEV.otf','fonts/RCG-NEV.LICENSE.txt','fonts/README.txt','MiSans-Light.woff2','MiSans-Bold.woff2'
    function Invoke-ApkTool($exe) {
        & $exe @args
        if ($LASTEXITCODE) { throw "$exe failed ($LASTEXITCODE)" }
    }
    function Get-EntryHash($entry) {
        $stream = $entry.Open()
        try { (Get-FileHash -InputStream $stream).Hash } finally { $stream.Dispose() }
    }

    New-Item -ItemType Directory -Force -Path build,dist | Out-Null
    Invoke-ApkTool "$jdk\java.exe" -jar "$bt\lib\apksigner.jar" verify $base
    Copy-Item -LiteralPath $base -Destination build\base.apk -Force
    $assets = $files | ForEach-Object { "assets/$_" }
    Invoke-ApkTool "$jdk\jar.exe" uf build\base.apk @assets
    Invoke-ApkTool "$bt\zipalign.exe" -f 4 build\base.apk build\aligned.apk
    Invoke-ApkTool "$jdk\java.exe" -jar "$bt\lib\apksigner.jar" sign --ks $key --ks-pass pass:android --v1-signing-enabled false --v4-signing-enabled false --out build\signed.apk build\aligned.apk
    Invoke-ApkTool "$jdk\java.exe" -jar "$bt\lib\apksigner.jar" verify --verbose build\signed.apk
    Invoke-ApkTool "$bt\zipalign.exe" -c 4 build\signed.apk

    # Keep the 2.3.1 native services, resources and attribution byte-identical.
    $original = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $base).Path)
    $signed = [IO.Compression.ZipFile]::OpenRead((Resolve-Path build\signed.apk).Path)
    try {
        foreach ($entry in $original.Entries) {
            $name = $entry.FullName
            if ($name -in $assets) { continue }
            $copy = $signed.GetEntry($name)
            if ((Get-EntryHash $entry) -ne (Get-EntryHash $copy)) { throw "Mismatch: $name" }
            if ($entry.CompressedLength -eq $entry.Length -and $copy.CompressedLength -ne $copy.Length) { throw "Unexpected compression: $name" }
        }
        foreach ($name in $assets) {
            if ((Get-FileHash $name).Hash -ne (Get-EntryHash $signed.GetEntry($name))) { throw "UI mismatch: $name" }
        }
        if ($signed.Entries.Count -ne $original.Entries.Count + ($files.Count - 1)) { throw 'Unexpected APK contents' }
        Write-Output "Verified all $($signed.Entries.Count) entries."
    } finally { $original.Dispose(); $signed.Dispose() }
    Copy-Item -LiteralPath build\signed.apk -Destination $apk -Force
    Get-FileHash $apk | Format-List
} finally { Pop-Location }


