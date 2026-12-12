param(
    [string]$PrismRoot = $env:PRISM_ROOT,
    [string]$InstanceName = "GTNH-2.9.0-FieldTest",
    [int]$TimeoutSeconds = 360,
    [switch]$IOReport,
    # 额外 JVM 参数，例如 -XX:StartFlightRecording=filename=...jfr 用于性能剖析
    [string]$ExtraJvmArgs = ""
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
if ([string]::IsNullOrWhiteSpace($PrismRoot)) {
    throw "请通过 -PrismRoot 参数或 PRISM_ROOT 环境变量指定 PrismLauncher 根目录。"
}

$ProjectRoot = (Resolve-Path "$PSScriptRoot\..").Path
$InstanceDir = Join-Path $PrismRoot "instances\$InstanceName"
$McDir = Join-Path $InstanceDir ".minecraft"
$ModsDir = Join-Path $McDir "mods"
$InstanceCfg = Join-Path $InstanceDir "instance.cfg"
$LogsDir = Join-Path $ProjectRoot "logs"
if (-not (Test-Path $LogsDir)) { New-Item -ItemType Directory -Path $LogsDir | Out-Null }

$ReportFile = Join-Path $LogsDir $(if ($IOReport) { "phase4-fieldtest.txt" } else { "latest-fieldtest-result.txt" })
if (Test-Path $ReportFile) { Remove-Item -Force $ReportFile }

# 1. 找到最新构建的正式 reobfJar
$Jar = Get-ChildItem (Join-Path $ProjectRoot "build\libs") -Filter "gtnhuniversalcable-*.jar" |
    Where-Object { $_.Name -notmatch "-dev\.jar$|-sources\.jar$|-api\.jar$" } |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1

if (-not $Jar) {
    throw "No built reobfJar found in build\libs!"
}

# 1.5 游戏进程会锁住 mods 里的旧 jar，必须在部署前确认实例未运行
$RunningGame = Get-CimInstance Win32_Process -Filter "Name='java.exe' or Name='javaw.exe'" |
    Where-Object { $_.CommandLine -match [regex]::Escape("instances/$InstanceName") }
if ($RunningGame) {
    throw "实例 $InstanceName 的游戏进程仍在运行（PID $($RunningGame.ProcessId -join ',')），请先关闭游戏。"
}

Write-Host "[FieldTest] Deploying $($Jar.Name) -> $ModsDir"
Get-ChildItem $ModsDir -Filter "gtnhuniversalcable-*.jar" | Remove-Item -Force
Copy-Item $Jar.FullName (Join-Path $ModsDir $Jar.Name) -Force

# 1.6 已运行的 PrismLauncher 会缓存 instance.cfg，--launch 会转交给它而忽略注入的 JVM 参数，必须先关闭
$RunningPrism = Get-Process -Name "prismlauncher" -ErrorAction SilentlyContinue
if ($RunningPrism) {
    Write-Host "[FieldTest] Closing running PrismLauncher (PID $($RunningPrism.Id -join ',')) so it re-reads instance.cfg"
    $RunningPrism | ForEach-Object { $_.CloseMainWindow() | Out-Null }
    foreach ($Launcher in $RunningPrism) {
        if (-not $Launcher.HasExited -and -not $Launcher.WaitForExit(10000)) {
            throw "PrismLauncher did not close; refusing to terminate it forcibly."
        }
    }
    Start-Sleep -Seconds 1
}

# 2. 备份并临时注入 autotest JVM 参数
# 上次运行若被中断，或启动器在恢复后又写回了缓存配置，instance.cfg 会残留注入参数；先清掉再备份，避免逐次叠加
$OriginalCfgContent = Get-Content $InstanceCfg -Raw -Encoding UTF8
$InjectedPattern = '\s*(-Dgtnhuniversalcable\.autotest[\w.]*=\S*|-XX:StartFlightRecording=\S*)'
if ($OriginalCfgContent -match 'JvmArgs="[^"]*-Dgtnhuniversalcable\.autotest') {
    $CleanCfg = [regex]::Replace($OriginalCfgContent, 'JvmArgs="([^"]*)"', {
        param($m) 'JvmArgs="' + ([regex]::Replace($m.Groups[1].Value, $InjectedPattern, '')).Trim() + '"'
    })
    [IO.File]::WriteAllText($InstanceCfg, $CleanCfg, (New-Object Text.UTF8Encoding $false))
    Write-Host "[FieldTest] instance.cfg 残留上次注入的测试参数，已清理"
    $OriginalCfgContent = $CleanCfg
}
$OriginalCfgBytes = [IO.File]::ReadAllBytes($InstanceCfg)
$EscapedReport = $ReportFile -replace "\\", "/"
$SaveName = "uc-autotest-" + [guid]::NewGuid().ToString("N")
$AutoTestFlag = "-Dgtnhuniversalcable.autotest=true -Dgtnhuniversalcable.autotest.report=$EscapedReport -Dgtnhuniversalcable.autotest.save=$SaveName $ExtraJvmArgs".Trim()

try {
    if ($OriginalCfgContent -match 'JvmArgs="(.*)"') {
        $CurrentArgs = $Matches[1]
        $NewArgs = "$CurrentArgs $AutoTestFlag".Trim()
        $PatchedCfg = $OriginalCfgContent -replace 'JvmArgs=".*"', "JvmArgs=`"$NewArgs`""
    } else {
        $PatchedCfg = $OriginalCfgContent + "`r`nJvmArgs=`"$AutoTestFlag`"`r`n"
    }
    Set-Content -Path $InstanceCfg -Value $PatchedCfg -Encoding UTF8 -NoNewline
    Write-Host "[FieldTest] Injected autotest JVM args into instance.cfg"

    # 3. 启动真实 GTNH 2.9.0 实例
    $PrismExe = Join-Path $PrismRoot "prismlauncher.exe"
    Write-Host "[FieldTest] Launching PrismLauncher instance: $InstanceName ..."
    $StartTime = Get-Date
    $Proc = Start-Process -FilePath $PrismExe -ArgumentList "--launch", $InstanceName -WorkingDirectory $PrismRoot -WindowStyle Hidden -PassThru

    # 4. 等待测试报告生成、进程提前退出或超时
    $Deadline = $StartTime.AddSeconds($TimeoutSeconds)
    $ReportSeen = $false
    $SawJava = $false
    while ((Get-Date) -lt $Deadline) {
        if (Test-Path $ReportFile) {
            $ReportSeen = $true
            Write-Host "[FieldTest] Report generated at $(Get-Date)!"
            break
        }
        $JavaRunning = Get-Process -Name "javaw","java" -ErrorAction SilentlyContinue | Where-Object { $_.StartTime -ge $StartTime }
        if ($JavaRunning) {
            $SawJava = $true
        } elseif (-not $SawJava -and (Get-Date) -gt $StartTime.AddSeconds(120)) {
            # JVM 参数非法等情况下游戏进程瞬间退出，启动器停在错误对话框，不必等到超时
            Write-Host "[FieldTest] Minecraft JVM did not start within 120 seconds (check JVM args / PrismLauncher log)."
            break
        } elseif ($SawJava -and $Proc.HasExited) {
            Write-Host "[FieldTest] Game JVM exited early without report."
            break
        } elseif ($Proc.HasExited -and (Get-Date) -gt $StartTime.AddSeconds(30) -and
            -not (Get-Process -Name "prismlauncher" -ErrorAction SilentlyContinue)) {
            Write-Host "[FieldTest] Launcher exited before starting Minecraft."
            break
        }
        $CrashDir = Join-Path $McDir "crash-reports"
        if (Test-Path $CrashDir) {
            $NewCrash = Get-ChildItem $CrashDir -Filter "crash-*.txt" |
                Where-Object { $_.LastWriteTime -gt $StartTime } |
                Sort-Object LastWriteTime -Descending |
                Select-Object -First 1
            if ($NewCrash) {
                Write-Host "[FieldTest] CRASH DETECTED: $($NewCrash.FullName)"
                Get-Content $NewCrash.FullName -TotalCount 80
                break
            }
        }
        Start-Sleep -Seconds 2
    }

    # 等待游戏优雅退出（最多 20 秒）
    if ($ReportSeen) {
        Start-Sleep -Seconds 8
    }

    # 5. 输出报告和日志摘要
    $FmlLog = Join-Path $McDir "logs\fml-client-latest.log"
    if (Test-Path $FmlLog) {
        Write-Host "=== UC-FieldTest & Mixin lines from fml-client-latest.log ==="
        Select-String -Path $FmlLog -Pattern "UC-FieldTest|gtnhuniversalcable|MixinPathingCalculation|MixinGridNode|UniversalCableLateMixins" |
            Select-Object -Last 60 |
            ForEach-Object { Write-Host $_.Line }
    }

    # AE2 频道分配内部错误：万用线缆下游接原版线缆时不应出现
    $AeChannelErrors = @()
    if (Test-Path $FmlLog) {
        $AeChannelErrors = @(Select-String -Path $FmlLog -Pattern "Internal channel assignment error")
    }
    Write-Host "[FieldTest] AE2 internal channel assignment errors: $($AeChannelErrors.Count)"
    $AeChannelErrors | Select-Object -First 3 | ForEach-Object { Write-Host $_.Line }

    if ($ReportSeen) {
        Write-Host "================ FIELD TEST REPORT ================"
        Get-Content $ReportFile -Encoding UTF8
        if (-not (Select-String -Path $ReportFile -Pattern 'SUMMARY: \d+ PASSED, 0 FAILED')) { exit 1 }
        if ($AeChannelErrors.Count -gt 0) { exit 1 }
        Write-Host "==================================================="
        # 显式返回 0：脚本未调用外部程序时 $LASTEXITCODE 为空，调用方无法判断成功
        exit 0
    } else {
        Write-Host "[FieldTest] No report generated within $TimeoutSeconds seconds."
        $LatestLog = Join-Path $McDir "logs\latest.log"
        if (Test-Path $LatestLog) {
            Write-Host "=== Tail of latest.log ==="
            Get-Content $LatestLog -Tail 50
        }
        exit 2
    }
} finally {
    # 无论成功或失败，100% 恢复原始 instance.cfg
    [IO.File]::WriteAllBytes($InstanceCfg, $OriginalCfgBytes)
    Write-Host "[FieldTest] Restored original instance.cfg"

    # 清理本次生成的临时测试存档，避免污染用户存档列表
    $SavesDir = Join-Path $McDir "saves"
    $TestSave = Join-Path $SavesDir $SaveName
    if ($ReportSeen -and (Test-Path -LiteralPath $TestSave)) {
        $ResolvedSave = (Resolve-Path -LiteralPath $TestSave).Path
        if ((Split-Path $ResolvedSave) -eq (Resolve-Path $SavesDir).Path) {
            Remove-Item -Recurse -Force -LiteralPath $ResolvedSave
        }
    }
}
