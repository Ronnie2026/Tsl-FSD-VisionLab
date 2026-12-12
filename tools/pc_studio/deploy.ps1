param(
    [Parameter(Mandatory)][ipaddress]$Address,
    [Parameter(Mandatory)][string]$Python,
    [string]$Serial
)
$ErrorActionPreference = 'Stop'
$ip = $Address.IPAddressToString
$adapter = Get-NetIPAddress -AddressFamily IPv4 -IPAddress $ip
if ($adapter.PrefixLength -ne 24 -or $ip -notmatch '^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)') {
    throw 'Select a private IPv4 /24 LAN interface'
}
$dest = "$env:LOCALAPPDATA\VisionLab\Studio"
$cwd = "$dest\tools\pc_studio"
$pythonw = Join-Path (Split-Path $Python) 'pythonw.exe'
$task = 'VisionLab-Studio'
$rule = 'VisionLab-Diagnostics-LAN'
$root = (Resolve-Path "$PSScriptRoot\..\..").Path
$models = 'android-app\app\src\main\assets\models'
foreach ($dir in @("$cwd\web","$dest\tools\replay_eval","$dest\$models")) {
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
}
Copy-Item "$PSScriptRoot\*.py" $cwd
Copy-Item "$PSScriptRoot\web\*.html" "$cwd\web"
Copy-Item "$root\tools\replay_eval\diagnostics.py" "$dest\tools\replay_eval"
Copy-Item "$root\$models\yolo*.onnx" "$dest\$models"
Push-Location $cwd
try {
    & $Python -c 'import portal,onnxruntime,PIL,numpy'
    if ($LASTEXITCODE) { throw 'Check Python dependencies' }
} finally { Pop-Location }
if (Get-ScheduledTask -TaskName $task -ErrorAction SilentlyContinue) {
    Stop-ScheduledTask -TaskName $task
    Start-Sleep -Seconds 1
}
if (Get-NetTCPConnection -LocalPort 8787 -State Listen -ErrorAction SilentlyContinue) { throw 'Port 8787 occupied' }
Get-NetFirewallRule -Name $rule -ErrorAction SilentlyContinue | Remove-NetFirewallRule
New-NetFirewallRule -Name $rule -DisplayName 'VisionLab Studio (LAN)' -Direction Inbound -Action Allow -Protocol TCP -LocalPort 8787 -LocalAddress $ip -RemoteAddress ($ip -replace '\.\d+$','.0/24') -InterfaceAlias $adapter.InterfaceAlias -Profile Any -Program $pythonw | Out-Null
$user = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
$action = New-ScheduledTaskAction -Execute $pythonw -Argument "portal.py --ip $ip" -WorkingDirectory $cwd
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $user
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1)
$principal = New-ScheduledTaskPrincipal -UserId $user -LogonType Interactive -RunLevel Limited
Register-ScheduledTask -TaskName $task -Action $action -Trigger $trigger -Settings $settings -Principal $principal -Force | Out-Null
Start-ScheduledTask -TaskName $task
Start-Sleep -Seconds 3
& $Python -c 'import http.client as h; c=h.HTTPConnection("127.0.0.1",8787,timeout=3);c.request("GET","/");assert c.getresponse().status==200'
if ($LASTEXITCODE) { throw 'Portal startup failed' }
if ($Serial) {
    & $Python "$PSScriptRoot\pair.py" $Serial
    if ($LASTEXITCODE) { throw 'USB pairing failed' }
}
Write-Output 'http://127.0.0.1:8787/'