# Windows: an installed older version finds the new one, refuses it under a false version number, and replaces itself
# without a window, and also when its window was left open. The keys, the site and the older version are made here and thrown away.
# Usage: powershell -File desktop/tests/update.ps1 <new installer.exe>
param([string]$Setup)
$ErrorActionPreference = 'Stop'
Set-Location "$PSScriptRoot\.."
. "$PSScriptRoot\windows-seen.ps1"
$version = [regex]::Match((Get-Content Cargo.toml -Raw), '(?m)^version = "(.+?)"').Groups[1].Value
$t = Join-Path $env:TEMP 'zev-update'; $site = "$t\site"
New-Item -ItemType Directory -Force $site | Out-Null
$tauri = '@tauri-apps/cli@2.13.1'
function Run { $ErrorActionPreference = 'Continue'; & cmd /c "npx -y $tauri $args 2>&1" | Select-Object -Last 4 | ForEach-Object { "$_" }; if ($LASTEXITCODE) { throw "tauri $($args[0]) failed" } }
Run signer generate --ci -p test -w "$t\key" | Out-Null
Copy-Item $Setup "$site\new.exe"
Run signer sign -f "$t\key" -p test --app-version $version "$site\new.exe" | Out-Null
$sig = (Get-Content "$site\new.exe.sig" -Raw).Trim()
@{ version = '0.0.1'; plugins = @{ updater = @{ endpoints = @('http://127.0.0.1:4777/desktop.json'); dangerousInsecureTransportProtocol = $true; pubkey = (Get-Content "$t\key.pub" -Raw).Trim() } } } |
  ConvertTo-Json -Depth 6 | ForEach-Object { [IO.File]::WriteAllText("$t\old.json", $_) }
$env:ZEV_UPDATE_QUIET = '4'
Run build --bundles nsis --config "$t\old.json"
function Offer($v) { [IO.File]::WriteAllText("$site\desktop.json", (@{ version = $v; platforms = @{ 'windows-x86_64' = @{ url = 'http://127.0.0.1:4777/new.exe'; signature = $sig } } } | ConvertTo-Json -Depth 5)) }
$exe = "$env:LOCALAPPDATA\Zev Voice\zev-voice.exe"
function Installed { try { (Get-Item $exe).VersionInfo.ProductVersion } catch { '' } }
function Stop-App { Get-Process zev-voice -ErrorAction SilentlyContinue | Stop-Process -Force; Start-Sleep 2 }
Stop-App
$old = (Get-Item target\release\bundle\nsis\*_0.0.1_*-setup.exe).FullName
Start-Process $old -ArgumentList '/S' -Wait
if ((Installed) -ne '0.0.1') { throw "The older version is not installed: $(Installed)" }
$server = Start-Process python -PassThru -WindowStyle Hidden -ArgumentList '-m', 'http.server', '4777', '--bind', '127.0.0.1', '--directory', $site -RedirectStandardError "$t\site.log"
try {
  Offer '9.9.9'; Start-Process $exe -ArgumentList '--hidden'; Start-Sleep 25
  Copy-Item "$t\site.log" "$t\seen.log"
  if (-not (Select-String -Path "$t\seen.log" -Pattern 'new.exe' -Quiet)) { Get-Content "$t\seen.log"; throw 'It never asked for the file' }
  if ((Installed) -ne '0.0.1') { throw 'It took a file signed for another version' }
  'A false version number is refused'
  Stop-App; Offer $version; Start-Process $exe -ArgumentList '--hidden'
  $until = (Get-Date).AddSeconds(90)
  while ((Installed) -ne $version -and (Get-Date) -lt $until) { Start-Sleep 1 }
  if ((Installed) -ne $version) { Get-Content "$t\site.log"; throw "Still $(Installed)" }
  Start-Sleep 10
  if (-not (Get-Process zev-voice -ErrorAction SilentlyContinue)) { throw 'It did not start again' }
  if ([Seen]::Count()) { throw 'It opened its window in front of the user' }
  "Updated itself from 0.0.1 to $version and started again, unseen"
  # Its window was left open behind another program: it still updates, and comes back with the window open.
  Stop-App; Start-Process $old -ArgumentList '/S' -Wait
  if ((Installed) -ne '0.0.1') { throw "The older version is not back: $(Installed)" }
  Start-Process $exe; Start-Sleep 3
  if (-not [Seen]::Count()) { throw 'Its window did not open' }
  $other = Start-Process notepad -PassThru
  $until = (Get-Date).AddSeconds(90)
  while ((Installed) -ne $version -and (Get-Date) -lt $until) { Start-Sleep 1 }
  if ((Installed) -ne $version) { throw "Still $(Installed) with the window open behind another program" }
  Start-Sleep 10
  if ([Seen]::Count() -ne 1) { throw 'The window that was open did not come back' }
  'Updated itself with its window open behind another program, and the window came back'
} finally { Stop-App; Stop-Process $server.Id; if ($other) { Stop-Process $other.Id -ErrorAction SilentlyContinue } }
