# Checks on a real Windows desktop what unit tests cannot: pasting into another program, the installer, the shortcut.
# Usage: powershell -File desktop/tests/windows.ps1 <folder for pictures> <installer.exe>
param([string]$Out, [string]$Setup)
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

# 1. Another program's text box gets the text, letter for letter.
$box = @'
Add-Type -AssemblyName System.Windows.Forms
$f = New-Object System.Windows.Forms.Form -Property @{ Text = 'Paste here'; TopMost = $true; Width = 600; Height = 200 }
$t = New-Object System.Windows.Forms.TextBox -Property @{ Multiline = $true; Dock = 'Fill' }
$t.Add_TextChanged({ [IO.File]::WriteAllText("$env:OUT\typed.txt", $t.Text) })
$f.Controls.Add($t); $f.Add_Shown({ $f.Activate(); $t.Focus() }); [void]$f.ShowDialog()
'@
$env:OUT = $Out
Set-Content "$Out\box.ps1" $box
$form = Start-Process powershell -PassThru -ArgumentList '-STA', '-ExecutionPolicy', 'Bypass', '-WindowStyle', 'Hidden', '-File', "$Out\box.ps1"
Start-Sleep 6
[void](New-Object -ComObject WScript.Shell).AppActivate('Paste here')
Start-Sleep 1
Push-Location desktop
$ErrorActionPreference = 'Continue'
cargo test types_into -- --ignored --nocapture 2>&1 | Select-Object -Last 12 | ForEach-Object { "$_" }
$code = $LASTEXITCODE
if (-not $code) { cargo test sees_text -- --ignored --nocapture 2>&1 | Select-Object -Last 8 | ForEach-Object { "$_" }; $code = $LASTEXITCODE; Shot 'selected' }
$ErrorActionPreference = 'Stop'
Pop-Location
Shot 'paste'
Stop-Process $form.Id
if ($code) { throw 'The paste test failed' }
$typed = [IO.File]::ReadAllText("$Out\typed.txt")
$want = -join ([char[]](71,105,116,72,117,98,32,1076,1101,1101,1088,32,112,117,115,104,32,1093,1080,1081,1083,1101,1101,44,32,53,37,32,1257,1089,1083,1257,1257))
if ($typed -cne $want) { throw "Wrong text in the box: $typed" }
'Pasting works'

# 2. The installer works without questions, the app starts and its shortcut answers.
Start-Process $Setup -ArgumentList '/S' -Wait
$exe = "$env:LOCALAPPDATA\Zev Voice\zev-voice.exe"
if (-not (Test-Path $exe)) { throw 'Not installed' }
# Open it again and again: a window that sometimes never comes is worse than one that never does.
foreach ($n in 1..8) {
  $app = Start-Process $exe -PassThru
  $from = Get-Date; $until = $from.AddSeconds(15)
  do { Start-Sleep -Milliseconds 300; $app.Refresh() } while (-not $app.HasExited -and -not [Seen]::Count() -and (Get-Date) -lt $until)
  if ($app.HasExited) { throw "The app closed by itself (start $n)" }
  if (-not [Seen]::Count()) {
    # Slow or stuck? They need different repairs, so the log has to say which.
    Shot 'app'
    $web = @(Get-Process msedgewebview2 -ErrorAction SilentlyContinue).Count
    "Start ${n}: no window after 15 s, answers: $($app.Responding), processor $($app.CPU) s, web processes: $web, all: $([Seen]::All($app.Id))"
    $more = (Get-Date).AddSeconds(60)
    do { Start-Sleep -Milliseconds 500; $app.Refresh() } while (-not $app.HasExited -and -not [Seen]::Count() -and (Get-Date) -lt $more)
    Shot 'app-late'
    throw "The window did not open in 15 s (start $n). After $([int]((Get-Date) - $until).TotalSeconds + 15) s: $([Seen]::Count()) window(s), $([Seen]::All($app.Id))"
  }
  "Start ${n}: $([int]((Get-Date) - $from).TotalMilliseconds) ms"
  if ($n -lt 8) { Stop-Process $app.Id; $app.WaitForExit(); Start-Sleep -Milliseconds 500 }
}
Start-Sleep 6
Shot 'app'
if ($app.HasExited) { throw 'The app closed by itself' }
[System.Windows.Forms.SendKeys]::SendWait('^%z')
Start-Sleep 1
Shot 'shortcut'
if ($app.HasExited) { throw 'The app closed after the shortcut' }
Stop-Process $app.Id
'The installed app runs'
