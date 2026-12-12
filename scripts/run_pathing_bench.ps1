<#
.SYNOPSIS
    AE2 寻路性能复测：构建当前源码，多轮运行实机回归，汇总 T50/T52 的寻路耗时并生成 Markdown 报告。

.DESCRIPTION
    每轮调用 scripts/run_fieldtest.ps1（真实 GTNH 客户端，约 4 分钟），从测试报告中提取：
      - T50：完整 PathingCalculation 耗时（万用 vs 原版致密）与整次重算 tick 耗时
      - T52：叶子设备挂上/拆下的增量更新耗时（首次冷态 + 热态 200 次中位）与同网完整重算 tick 中位
    结果写入 logs/pathing-bench/<yyyy-MM-dd HH-mm-ss>.md，每轮原始报告另存同名 -roundN.txt。
    运行前需关闭测试客户端；本脚本不改动工作树。

.EXAMPLE
    .\scripts\run_pathing_bench.ps1 -Rounds 3
    .\scripts\run_pathing_bench.ps1 -Rounds 1 -SkipBuild -Jfr
#>
param(
    [int]$Rounds = 3,
    # 跳过构建，直接测 build/libs 中最新的 jar
    [switch]$SkipBuild,
    # 第 1 轮附带 JFR 采样，并汇总寻路相关的热点方法
    [switch]$Jfr,
    [int]$TimeoutSeconds = 600,
    [string]$PrismRoot = $env:PRISM_ROOT,
    [string]$InstanceName = "GTNH-2.9.0-FieldTest"
)

$ErrorActionPreference = "Stop"
$ProjectRoot = (Resolve-Path "$PSScriptRoot\..").Path
$OutDir = Join-Path $ProjectRoot "logs\pathing-bench"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$Stamp = Get-Date -Format "yyyy-MM-dd HH-mm-ss"
$ReportPath = Join-Path $OutDir "$Stamp.md"
$FieldReport = Join-Path $ProjectRoot "logs\latest-fieldtest-result.txt"
$Inv = [Globalization.CultureInfo]::InvariantCulture

if (-not $SkipBuild) {
    Write-Host "[Bench] 构建当前源码 ..."
    Push-Location $ProjectRoot
    try {
        & .\gradlew.bat build -x test --no-daemon -q
        if ($LASTEXITCODE -ne 0) { throw "构建失败（exit $LASTEXITCODE）" }
    } finally { Pop-Location }
}

# 每项指标：名称、所属测试、正则（第一个分组为数值，单位 ms 或倍数）
$Metrics = [ordered]@{
    "T50 完整寻路·万用 (ms)"        = '万用 \d+ 节点 ([\d.]+) ms/次'
    "T50 完整寻路·原版致密 (ms)"    = '原版致密 \d+ 节点 ([\d.]+) ms/次'
    "T50 耗时比 万用/致密"          = '耗时比 ([\d.]+)'
    "T50 整次重算 tick·万用 (ms)"   = '整次重算 tick[^；]*万用 ([\d.]+) ms'
    "T50 整次重算 tick·致密 (ms)"   = '整次重算 tick[^；]*致密 ([\d.]+) ms'
    "T52 冷态首次挂上 (ms)"         = '挂上 增量 ([\d.]+) ms'
    "T52 冷态首次拆下 (ms)"         = '拆下 增量 ([\d.]+) ms'
    "T52 热态挂上中位 (ms)"         = '中位：挂上 ([\d.]+) ms'
    "T52 热态拆下中位 (ms)"         = '中位：挂上 [\d.]+ ms、拆下 ([\d.]+) ms'
    "T52 同网完整重算 tick 中位 (ms)" = '完整重算 ([\d.]+) ms（加速'
    "T52 增量加速倍数"              = '（加速 ([\d.]+)×）'
}

$Results = @()
$JfrFile = $null
$InstanceDir = $null
for ($r = 1; $r -le $Rounds; $r++) {
    Write-Host "[Bench] 第 $r/$Rounds 轮实机回归 ..."
    $Extra = ""
    if ($Jfr -and $r -eq 1) {
        # 启动器按空格切分 JVM 参数，且项目路径含非 ASCII 字符；先录到临时目录的纯 ASCII 路径，结束后再移入 logs
        $JfrFile = Join-Path ([IO.Path]::GetTempPath()) ("uc-pathing-bench-" + ($Stamp -replace '[^\d]', '') + ".jfr")
        $Extra = "-XX:StartFlightRecording=filename=$($JfrFile -replace '\\', '/'),settings=profile,dumponexit=true"
    }
    $FieldArgs = @{ TimeoutSeconds = $TimeoutSeconds; InstanceName = $InstanceName; ExtraJvmArgs = $Extra }
    if ($PrismRoot) { $FieldArgs.PrismRoot = $PrismRoot }
    # run_fieldtest.ps1 用 Write-Host 输出，需合并全部流才能解析
    $Output = & (Join-Path $PSScriptRoot "run_fieldtest.ps1") @FieldArgs *>&1 | ForEach-Object { "$_" }
    $Exit = $LASTEXITCODE

    $Text = if (Test-Path $FieldReport) { Get-Content $FieldReport -Raw -Encoding UTF8 } else { "" }
    Set-Content -Path (Join-Path $OutDir "$Stamp-round$r.txt") -Value $Text -Encoding UTF8

    $Row = [ordered]@{ Round = $r; Exit = $Exit }
    $Row.Summary = if ($Text -match 'SUMMARY: (\d+ PASSED, \d+ FAILED)') { $Matches[1] } else { "无报告" }
    $AeLine = $Output | Where-Object { $_ -match 'AE2 internal channel assignment errors: (\d+)' } | Select-Object -Last 1
    $Row.AeErrors = if ($AeLine -match ': (\d+)') { [int]$Matches[1] } else { -1 }
    $Row.Failed = @($Text -split "`r?`n" | Where-Object { $_ -match '^\[FAIL\]' })
    foreach ($Name in $Metrics.Keys) {
        $Row[$Name] = if ($Text -match $Metrics[$Name]) { [double]::Parse($Matches[1], $Inv) } else { $null }
    }
    $Deploy = $Output | Where-Object { $_ -match 'Deploying .+ -> (.+)\\\.minecraft\\mods$' } | Select-Object -Last 1
    if ($Deploy -match ' -> (.+)\\\.minecraft\\mods$') { $InstanceDir = $Matches[1] }
    if ($JfrFile -and (Test-Path $JfrFile) -and -not $JfrFile.StartsWith($OutDir)) {
        $Moved = Join-Path $OutDir (($Stamp -replace ' ', '_') + ".jfr")
        Move-Item $JfrFile $Moved -Force
        $JfrFile = $Moved
    }
    $Results += [pscustomobject]$Row
    Write-Host "[Bench] 第 $r 轮：$($Row.Summary)，AE2 报错 $($Row.AeErrors)"
}

function Format-Num($v) {
    if ($null -eq $v) { return "—" }
    if ([math]::Abs($v) -ge 10) { return $v.ToString("0.#", $Inv) }
    return $v.ToString("0.####", $Inv)
}

$Commit = (git -C $ProjectRoot rev-parse --short HEAD).Trim()
$Dirty = if (git -C $ProjectRoot status --porcelain) { "（含未提交改动）" } else { "" }
$Branch = (git -C $ProjectRoot rev-parse --abbrev-ref HEAD).Trim()
$Jar = Get-ChildItem (Join-Path $ProjectRoot "build\libs") -Filter "gtnhuniversalcable-*.jar" |
    Where-Object { $_.Name -notmatch "-dev\.jar$|-sources\.jar$|-api\.jar$" } |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
$Cpu = (Get-CimInstance Win32_Processor | Select-Object -First 1)
$MemGb = [math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1GB)

$Md = New-Object System.Collections.Generic.List[string]
$Md.Add("# AE2 寻路性能复测 $Stamp")
$Md.Add("")
$Md.Add("- 代码：``$Branch`` @ ``$Commit``$Dirty，jar ``$($Jar.Name)``")
$Md.Add("- 机器：$($Cpu.Name.Trim())（$($Cpu.NumberOfCores) 核 / $($Cpu.NumberOfLogicalProcessors) 线程），内存 $MemGb GB")
$Md.Add("- 场景：224 格线缆、896 台 ME 接口（1121 个 AE 节点）；万用网络全部设备在线，原版致密网络仅 32 台在线")
$Md.Add("- 轮数：$Rounds（每轮为一次完整实机回归，原始报告见同目录 ``$Stamp-roundN.txt``）")
$Md.Add("")
$Md.Add("## 汇总")
$Md.Add("")
$Md.Add("| 指标 | 中位 | 最小 | 最大 | 各轮 |")
$Md.Add("|---|---|---|---|---|")
foreach ($Name in $Metrics.Keys) {
    $Values = @($Results | ForEach-Object { $_.$Name } | Where-Object { $null -ne $_ })
    if ($Values.Count -eq 0) { $Md.Add("| $Name | — | — | — | — |"); continue }
    $Sorted = $Values | Sort-Object
    $Median = $Sorted[[int][math]::Floor(($Sorted.Count - 1) / 2)]
    $Each = ($Results | ForEach-Object { Format-Num $_.$Name }) -join " / "
    $Md.Add("| $Name | $(Format-Num $Median) | $(Format-Num $Sorted[0]) | $(Format-Num $Sorted[-1]) | $Each |")
}
$Md.Add("")
$Md.Add("## 各轮结果")
$Md.Add("")
$Md.Add("| 轮 | 回归 | AE2 频道报错 | 失败项 |")
$Md.Add("|---|---|---|---|")
foreach ($Row in $Results) {
    $Fails = if ($Row.Failed.Count) { ($Row.Failed | ForEach-Object { ($_ -replace '^\[FAIL\] ', '') -replace '\|', '/' }) -join "<br>" } else { "—" }
    $Md.Add("| $($Row.Round) | $($Row.Summary) | $($Row.AeErrors) | $Fails |")
}

if ($JfrFile -and (Test-Path $JfrFile)) {
    $JfrExe = $null
    $CfgPath = if ($InstanceDir) { Join-Path $InstanceDir "instance.cfg" } else { "" }
    if ($CfgPath -and (Test-Path $CfgPath)) {
        $JavaPath = (Select-String -Path $CfgPath -Pattern '^JavaPath=(.*)$').Matches.Groups[1].Value
        $JfrExe = Join-Path (Split-Path $JavaPath) "jfr.exe"
    }
    $Md.Add("")
    $Md.Add("## JFR 采样（第 1 轮）")
    $Md.Add("")
    if ($JfrExe -and (Test-Path $JfrExe)) {
        Write-Host "[Bench] 汇总 JFR 采样 ..."
        $Printed = Join-Path $OutDir "$Stamp-samples.txt"
        & $JfrExe print --events jdk.ExecutionSample --stack-depth 64 $JfrFile | Set-Content -Path $Printed -Encoding UTF8
        $Total = 0; $Pathing = 0; $Ours = 0
        $Top = @{}
        $Frames = New-Object System.Collections.Generic.List[string]
        $Flush = {
            if ($Frames.Count -eq 0) { return }
            $script:Total++
            $Stack = $Frames -join "`n"
            if ($Stack -match 'PathGridCache|PathingCalculation|UniversalIncrementalPathing') {
                $script:Pathing++
                # 本模组寻路代码：ae2 包与合并进 AE 类的 Mixin 处理方法（名称带 uc$）；不含基准测试自身（test 包）
                if ($Stack -match 'com\.gtnh\.universalcable\.ae2\.|uc\$') { $script:Ours++ }
                $Head = ($Frames[0] -replace '\s+line:.*$', '').Trim()
                $script:Top[$Head] = 1 + [int]$script:Top[$Head]
            }
            $Frames.Clear()
        }
        foreach ($Line in [IO.File]::ReadLines($Printed)) {
            if ($Line -match '^jdk\.ExecutionSample') { & $Flush }
            elseif ($Line -match '^\s{4}([\w$.<>/]+\(.*)$') { $Frames.Add($Matches[1]) }
        }
        & $Flush
        $Md.Add("- 采样总数 $Total，其中调用栈含寻路（PathGridCache / PathingCalculation / 增量寻路）$Pathing 个，其中经过本模组寻路代码（增量寻路、万用入口继承等）$Ours 个")
        $Md.Add("- 寻路相关样本的栈顶方法前 10：")
        $Md.Add("")
        $Top.GetEnumerator() | Sort-Object Value -Descending | Select-Object -First 10 |
            ForEach-Object { $Md.Add("  - $($_.Value) × ``$($_.Key)``") }
        Remove-Item $Printed
    } else {
        $Md.Add("- 已录制 ``$(Split-Path $JfrFile -Leaf)``，但未找到实例 JRE 的 jfr.exe，未做汇总")
    }
}

Set-Content -Path $ReportPath -Value ($Md -join "`r`n") -Encoding UTF8
Write-Host "[Bench] 报告：$ReportPath"
Get-Content $ReportPath -Encoding UTF8

if (@($Results | Where-Object { $_.Exit -ne 0 }).Count -gt 0) { exit 1 }
