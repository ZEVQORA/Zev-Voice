# Checks the package for the Microsoft Store on a real Windows: it goes in, opens, writes into another program and starts with
# the computer the way Windows wants. A certificate made here takes the place of Microsoft's; it is thrown away with the computer.
# Usage: powershell -File desktop/tests/store.ps1 <folder for pictures> <package.msix> <the test program of `cargo test`>
param([string]$Out, [string]$Package, [string]$Tests)
$ErrorActionPreference = 'Stop'
New-Item -ItemType Directory -Force $Out | Out-Null
$Out = (Resolve-Path $Out).Path
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
. "$PSScriptRoot\windows-seen.ps1"
function Shot($name) {
  $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
  $i = New-Object System.Drawing.Bitmap $b.Width, $b.Height
  [System.Drawing.Graphics]::FromImage($i).CopyFromScreen(0, 0, 0, 0, $b.Size)
  $i.Save("$Out\$name.png")
}
# The pictures of the store page must be at least 1366 x 768.
try { Set-DisplayResolution -Width 1920 -Height 1080 -Force } catch { "The screen stays small: $_" }

# 1. Windows takes the package. The one for the Store stays as it is: only the copy is signed.
$copy = Join-Path $env:TEMP 'zev-store-test.msix'
Copy-Item $Package $copy -Force
$who = (Get-Content "$PSScriptRoot\..\store\identity.json" -Raw | ConvertFrom-Json)
$cert = New-SelfSignedCertificate -Type Custom -Subject $who.publisher -KeyUsage DigitalSignature -CertStoreLocation Cert:\CurrentUser\My `
  -TextExtension @('2.5.29.37={text}1.3.6.1.5.5.7.3.3', '2.5.29.19={text}')
$public = Join-Path $env:TEMP 'zev-store-test.cer'
[void](Export-Certificate -Cert $cert -FilePath $public)
[void](Import-Certificate -FilePath $public -CertStoreLocation Cert:\LocalMachine\TrustedPeople)
$kit = Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\signtool.exe" | Sort-Object { [version]$_.Directory.Parent.Name } | Select-Object -Last 1
& $kit sign /fd SHA256 /sha1 $cert.Thumbprint $copy
if ($LASTEXITCODE) { throw 'Not signed' }
Add-AppxPackage $copy
$in = Get-AppxPackage $who.name
if (-not $in) { throw 'Not installed' }
"Installed $($in.PackageFullName)"

# 2. It opens from the Start menu, and what runs is the packaged one.
Get-Process zev-voice -ErrorAction SilentlyContinue | Stop-Process
(New-Object -ComObject Shell.Application).MinimizeAll() # nothing else in the pictures
Start-Process explorer.exe "shell:AppsFolder\$($in.PackageFamilyName)!ZevVoice"
$until = (Get-Date).AddSeconds(40)
do { Start-Sleep -Milliseconds 500 } while (-not [Seen]::Count() -and (Get-Date) -lt $until)
$app = Get-Process zev-voice -ErrorAction SilentlyContinue
if (-not $app -or -not [Seen]::Count()) { Shot 'store-app'; throw 'The window did not open' }
if ($app.Path -notlike "$($in.InstallLocation)*") { throw "Another one runs: $($app.Path)" }
Start-Sleep 6
Shot 'store-app'
'The packaged app opens'

# 3. Its shortcut works in another program, and the text goes there: Latin letters become Cyrillic, without the internet.
$box = @'
Add-Type -AssemblyName System.Windows.Forms
$f = New-Object System.Windows.Forms.Form -Property @{ Text = 'Write here'; TopMost = $true; Width = 600; Height = 200 }
$t = New-Object System.Windows.Forms.TextBox -Property @{ Multiline = $true; Dock = 'Fill'; Text = 'sain bnuu' }
$t.Add_TextChanged({ [IO.File]::WriteAllText("$env:OUT\turned.txt", $t.Text) })
$f.Controls.Add($t); $f.Add_Shown({ $f.Activate(); $t.Focus(); $t.Select(9, 0) }); [void]$f.ShowDialog()
'@
$env:OUT = $Out
Set-Content "$Out\write.ps1" $box
$form = Start-Process powershell -PassThru -ArgumentList '-STA', '-ExecutionPolicy', 'Bypass', '-WindowStyle', 'Hidden', '-File', "$Out\write.ps1"
Start-Sleep 6
[void](New-Object -ComObject WScript.Shell).AppActivate('Write here')
Start-Sleep 1
[System.Windows.Forms.SendKeys]::SendWait('^%c')
$want = -join ([char[]](1089,1072,1081,1085,32,1073,1072,1081,1085,1072,32,1091,1091))
$until = (Get-Date).AddSeconds(12); $typed = ''
do { Start-Sleep -Milliseconds 500; if (Test-Path "$Out\turned.txt") { $typed = [IO.File]::ReadAllText("$Out\turned.txt") } } while ($typed -cne $want -and (Get-Date) -lt $until)
Shot 'store-letters'
Stop-Process $form.Id
if ($typed -cne $want) { throw "Wrong text in the box: '$typed'" }
if ($app.HasExited) { throw 'The app closed by itself' }
'It writes into another program'
Stop-Process $app.Id

# 4. Inside the package: does it know where it is, and may it start with the computer?
[void](New-Item -Force HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\AppModelUnlock)
Set-ItemProperty HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\AppModelUnlock AllowDevelopmentWithoutDevLicense 1
# A server keeps the microphone closed to everybody. People's computers have it open, and Windows asks about each program.
foreach ($root in 'HKLM:', 'HKCU:') {
  $key = "$root\SOFTWARE\Microsoft\Windows\CurrentVersion\CapabilityAccessManager\ConsentStore\microphone"
  "$root microphone: $((Get-ItemProperty $key -ErrorAction SilentlyContinue).Value)"
  if (-not (Test-Path $key)) { [void](New-Item -Force $key) }
  Set-ItemProperty $key Value Allow
}
$said = "$Out\inside.txt"
Invoke-CommandInDesktopPackage -PackageFamilyName $in.PackageFamilyName -AppId ZevVoice -PreventBreakaway -Command cmd.exe `
  -Args "/c set ZEV_SAID=$said&& `"$Tests`" inside_the_package --ignored > `"$Out\inside.log`" 2>&1"
$until = (Get-Date).AddSeconds(30)
do { Start-Sleep -Milliseconds 500 } while (-not (Test-Path $said) -and (Get-Date) -lt $until)
Start-Sleep 4
Shot 'store-microphone'
Start-Sleep 7
if (-not (Test-Path $said)) { throw "Nothing from inside: $(Get-Content "$Out\inside.log" -Raw -ErrorAction SilentlyContinue)" }
$said = Get-Content $said; $said
foreach ($line in 'packaged true', 'starts false', 'on Ok(()) true', 'off Ok(()) false') { if ($said -notcontains $line) { throw "Missing: $line" } }

# 5. It goes away without leaving anything.
Remove-AppxPackage $in.PackageFullName
if (Get-AppxPackage $who.name) { throw 'Still installed' }
'The package is good'
