$ErrorActionPreference='Stop'
$apk=Join-Path $PSScriptRoot 'P7Show_v2.3.1.apk'
if (!(Test-Path $apk)) {
    curl.exe -fL --retry 2 -o "$apk.part" https://github.com/Hades-Heyds/P7Show/releases/download/v2.3.1/P7Show_v2.3.1.apk
    if ($LASTEXITCODE) {throw 'Download failed'}
    Move-Item "$apk.part" $apk
}
if ((Get-FileHash $apk).Hash -ne '89287EC2987E6B520F7E6CB65CA7357302F341C6E67CFAFEC59851EA2DFC9C7E'){throw 'APK hash mismatch'}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[IO.Compression.ZipFile]::OpenRead($apk)
$root=[IO.Path]::GetFullPath("$PSScriptRoot\P7Show-v231\assets\")
try {
    foreach($entry in $zip.Entries){
        if (!$entry.FullName.StartsWith('assets/') -or !$entry.Name){continue}
        $dst=[IO.Path]::GetFullPath($root+$entry.FullName.Substring(7))
        if (!$dst.StartsWith($root)){throw 'Invalid path'}
        if (Test-Path -LiteralPath $dst){continue}
        [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($dst)) | Out-Null
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$dst)
    }
} finally {$zip.Dispose()}
if (!(Test-Path "$root\p7biglight.glb")){throw 'Missing car model'}
