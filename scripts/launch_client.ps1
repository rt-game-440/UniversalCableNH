param(
    [string]$PrismRoot = $env:PRISM_ROOT,
    [string]$InstanceName = "GTNH-2.9.0-FieldTest",
    [switch]$DeployOnly
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($PrismRoot)) {
    $PrismRoot = [Environment]::GetEnvironmentVariable("PRISM_ROOT", "User")
}
if ([string]::IsNullOrWhiteSpace($PrismRoot)) {
    $Lnk = Get-ChildItem "$env:USERPROFILE\Desktop", "$env:PUBLIC\Desktop" -Filter "*prism*.lnk" -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($Lnk) {
        $Target = (New-Object -ComObject WScript.Shell).CreateShortcut($Lnk.FullName).TargetPath
        if ($Target -and (Test-Path $Target)) { $PrismRoot = Split-Path $Target }
    }
}
if ([string]::IsNullOrWhiteSpace($PrismRoot) -or -not (Test-Path $PrismRoot)) {
    throw "无法定位 PrismLauncher 根目录，请传入 -PrismRoot 或设置 PRISM_ROOT 环境变量。"
}

$ProjectRoot = (Resolve-Path "$PSScriptRoot\..").Path
$InstanceDir = Join-Path $PrismRoot "instances\$InstanceName"
$ModsDir = Join-Path $InstanceDir ".minecraft\mods"
if (-not (Test-Path $ModsDir)) {
    throw "找不到实例 mods 目录: $ModsDir"
}

$Jar = Get-ChildItem (Join-Path $ProjectRoot "build\libs") -Filter "gtnhuniversalcable-*.jar" -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notmatch "-dev\.jar$|-sources\.jar$|-api\.jar$" } |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1

if (-not $Jar) {
    throw "build\libs 中未找到正式 reobfJar，请先运行 .\gradlew.bat build --no-daemon"
}

$RunningGame = Get-CimInstance Win32_Process -Filter "Name='java.exe' or Name='javaw.exe'" |
    Where-Object { $_.CommandLine -match [regex]::Escape($InstanceName) }
if ($RunningGame) {
    throw "实例 $InstanceName 仍在运行（PID $($RunningGame.ProcessId -join ',')），请先关闭游戏窗口后再部署。"
}

Write-Host "[LaunchClient] Deploying $($Jar.Name) -> $ModsDir"
Get-ChildItem $ModsDir -Filter "gtnhuniversalcable-*.jar" | Remove-Item -Force
Copy-Item $Jar.FullName (Join-Path $ModsDir $Jar.Name) -Force

if ($DeployOnly) {
    Write-Host "[LaunchClient] DeployOnly 指定，跳过启动客户端。"
    exit 0
}

$PrismExe = Join-Path $PrismRoot "prismlauncher.exe"
$Proc = Start-Process -FilePath $PrismExe -ArgumentList "--launch", $InstanceName -WorkingDirectory $PrismRoot -PassThru
Write-Host "[LaunchClient] 已通过 PrismLauncher 启动 $InstanceName (PID=$($Proc.Id))"
