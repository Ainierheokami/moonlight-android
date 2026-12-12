# Downloads the prebuilt libheokami_easytier.so (EasyTier core + JNI bridge) into
# app\src\main\jniLibs, so a fresh clone builds a complete APK without compiling EasyTier.
# Windows counterpart of scripts/fetch-easytier.sh; see that file for details.
#
#   powershell -ExecutionPolicy Bypass -File scripts\fetch-easytier.ps1
$ErrorActionPreference = 'Stop'
$repo = 'Ainierheokami/moonlight-android'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$key = (git rev-parse --short=12 HEAD:native/easytier-bridge).Trim()
if ($LASTEXITCODE -ne 0) { throw 'git rev-parse failed: run this inside the repository' }
git diff --quiet HEAD -- native/easytier-bridge
if ($LASTEXITCODE -ne 0) { Write-Warning 'native/easytier-bridge has local changes; the prebuilt matches HEAD, not your edits' }
$url = "https://github.com/$repo/releases/download/easytier-native-$key/easytier-jniLibs.tar.gz"

$tmp = Join-Path ([IO.Path]::GetTempPath()) ("easytier-" + [Guid]::NewGuid())
New-Item -ItemType Directory -Force "$tmp\x" | Out-Null
try {
  Write-Host "Downloading $url"
  [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
  try {
    Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile "$tmp\easytier.tar.gz"
  } catch {
    Write-Error "No prebuilt EasyTier library for tree $key. Build it with native/easytier-bridge/build.sh, or build the app without EasyTier."
    exit 1
  }
  tar -xzf "$tmp\easytier.tar.gz" -C "$tmp\x"
  if ($LASTEXITCODE -ne 0) { throw 'tar failed (Windows 10 1803+ ships tar.exe)' }
  $libs = Get-ChildItem -Recurse "$tmp\x" -Filter libheokami_easytier.so
  if (-not $libs) { throw 'The archive has no libheokami_easytier.so' }
  foreach ($so in $libs) {
    $abi = $so.Directory.Name
    $dest = Join-Path $root "app\src\main\jniLibs\$abi"
    New-Item -ItemType Directory -Force $dest | Out-Null
    Copy-Item $so.FullName $dest -Force
    Write-Host "Installed app\src\main\jniLibs\$abi\libheokami_easytier.so"
  }
} finally {
  Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
}
