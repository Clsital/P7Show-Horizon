$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $PSScriptRoot
$JavaHome = "C:\Users\26816\.gemini\antigravity\brain\69d10028-d535-46aa-bef1-4e7426e2b30d\scratch\tools\jdk17\jdk-17.0.21.1+2"
$AndroidHome = "C:\Users\26816\.gemini\antigravity\brain\69d10028-d535-46aa-bef1-4e7426e2b30d\scratch\tools\android-sdk"
if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\javac.exe")) { $JavaHome = $env:JAVA_HOME }
if ($env:ANDROID_HOME -and (Test-Path "$env:ANDROID_HOME\platforms\android-36\android.jar")) { $AndroidHome = $env:ANDROID_HOME }
$env:JAVA_HOME = $JavaHome
$env:ANDROID_HOME = $AndroidHome
$env:PATH = "$JavaHome\bin;$env:PATH"

$Javac = "$JavaHome\bin\javac.exe"
$D8 = "$AndroidHome\build-tools\37.0.0\d8.bat"
$AndroidJar = "$AndroidHome\platforms\android-36\android.jar"
$Dexdump = "$AndroidHome\build-tools\37.0.0\dexdump.exe"

$SrcDir = "$PSScriptRoot\src\cp"
$BuildDir = "$PSScriptRoot\build\classes"
$OutJar = "$Root\app\src\main\assets\carprobe\carprobe.jar"
$TempDexDir = "$PSScriptRoot\build\dexverify"

if (Test-Path $BuildDir) { Remove-Item -Recurse -Force $BuildDir }
New-Item -ItemType Directory -Force -Path $BuildDir | Out-Null

$Sources = Get-ChildItem -Path $SrcDir -Filter "*.java" | ForEach-Object { $_.FullName }
Write-Host "Compiling $($Sources.Count) sources with javac --release 8..."
& $Javac --release 8 -encoding UTF-8 -cp $AndroidJar -d $BuildDir $Sources
if ($LASTEXITCODE -ne 0) { throw "javac failed ($LASTEXITCODE)" }

$Classes = Get-ChildItem -Path $BuildDir -Recurse -Filter "*.class" | ForEach-Object { $_.FullName }
Write-Host "Dexing $($Classes.Count) class files into $OutJar..."
& $D8 --min-api 26 --lib $AndroidJar --output $OutJar $Classes
if ($LASTEXITCODE -ne 0) { throw "d8 failed ($LASTEXITCODE)" }

if (Test-Path $TempDexDir) { Remove-Item -Recurse -Force $TempDexDir }
New-Item -ItemType Directory -Force -Path $TempDexDir | Out-Null
$TmpZip = "$TempDexDir\carprobe.zip"
Copy-Item -Force $OutJar $TmpZip
Expand-Archive -Force -Path $TmpZip -DestinationPath $TempDexDir
$DexFile = "$TempDexDir\classes.dex"
if (-not (Test-Path $DexFile)) { throw "classes.dex missing inside $OutJar" }

$Descs = & $Dexdump -f $DexFile | Select-String -Pattern "Class descriptor"
Write-Host "Classes in $OutJar :"
$Descs | ForEach-Object { Write-Host "  $_" }
foreach ($req in @("Lcp/Probe;", "Lcp/AndroidCarClient;", "Lcp/PropSpec;", "Lcp/Json;")) {
    if (-not ($Descs -match [regex]::Escape($req))) {
        throw "Missing required class $req in $OutJar"
    }
}

$Item = Get-Item $OutJar
Write-Host "OK: $OutJar ($($Item.Length) bytes)"
