# Makes the package for the Microsoft Store from the program that `tauri build` has made. The Store signs it, so it is left unsigned.
# Usage: powershell -File desktop/store/pack.ps1 <folder for the .msix>
param([string]$Out)
$ErrorActionPreference = 'Stop'
$desktop = Split-Path $PSScriptRoot
New-Item -ItemType Directory -Force $Out | Out-Null
$Out = (Resolve-Path $Out).Path

$id = Get-Content "$PSScriptRoot\identity.json" -Raw | ConvertFrom-Json
if ((Get-Content "$desktop\Cargo.toml" -Raw) -notmatch '(?m)^version = "(\d+)\.(\d+)\.(\d+)"') { throw 'No version in Cargo.toml' }
# The Store takes no version that begins with 0, and keeps the last number for itself: 0.15.0 is 1.15.0.0 there, 1.0.0 will be 2.0.0.0.
$version = "$(1 + $Matches[1]).$($Matches[2]).$($Matches[3]).0"

$in = Join-Path ([IO.Path]::GetTempPath()) "zev-store-$PID"
New-Item -ItemType Directory $in | Out-Null
Copy-Item "$desktop\target\release\zev-voice.exe" $in
Copy-Item "$PSScriptRoot\assets" "$in\Assets" -Recurse
# On the taskbar the mark stands without a plate behind it, light or dark.
foreach ($one in Get-ChildItem "$in\Assets\*.targetsize-*.png") {
  foreach ($form in 'unplated', 'lightunplated') { Copy-Item $one "$in\Assets\$($one.BaseName)_altform-$form.png" }
}
$manifest = Get-Content "$PSScriptRoot\AppxManifest.xml" -Raw -Encoding UTF8
foreach ($one in @{ name = $id.name; publisher = $id.publisher; publisherName = $id.publisherName; version = $version }.GetEnumerator()) {
  $manifest = $manifest.Replace("{$($one.Key)}", [Security.SecurityElement]::Escape($one.Value))
}
[IO.File]::WriteAllText("$in\AppxManifest.xml", $manifest)

$kit = Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\makeappx.exe" | Sort-Object { [version]$_.Directory.Parent.Name } | Select-Object -Last 1
if (-not $kit) { throw 'The Windows SDK is not installed' }
function Kit($tool) {
  & (Join-Path $kit.DirectoryName $tool) @args | Select-Object -Last 4
  if ($LASTEXITCODE) { throw "$tool failed" }
}
# Which icon belongs to which size and theme.
$list = "$in-list.xml"
Kit makepri.exe createconfig /cf $list /dq mn-MN /pv 10.0.0 /o
# All in one file: the list that comes would cut the icons into packages of their own.
$config = [xml](Get-Content $list -Raw)
$cut = $config.resources.SelectSingleNode('packaging')
if ($cut) { [void]$config.resources.RemoveChild($cut); $config.Save($list) }
Kit makepri.exe new /pr $in /cf $list /mn "$in\AppxManifest.xml" /of "$in\resources.pri" /o
$file = "$Out\Zev-Voice-$version-store.msix"
Kit makeappx.exe pack /d $in /p $file /o
Remove-Item $in, $list -Recurse
"Made $file"
