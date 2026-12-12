param(
    [Parameter(Mandatory = $true, Position = 0)]
    [string]$ClassName,
    [string]$Filter = "",
    [switch]$Bytecode,
    [int]$ContextLines = 25
)

$ErrorActionPreference = "Stop"
$ProjectRoot = (Resolve-Path "$PSScriptRoot\..").Path
$CacheFile = Join-Path $ProjectRoot "build\tmp\dep-classpath.txt"
$DepsGradle = Join-Path $ProjectRoot "dependencies.gradle"

function Build-Classpath {
    $entries = New-Object System.Collections.Generic.List[string]
    $patchedMc = Join-Path $ProjectRoot "build\classes\java\patchedMc"
    if (Test-Path $patchedMc) { $entries.Add($patchedMc) }

    $gradleModules = Join-Path $env:USERPROFILE ".gradle\caches\modules-2\files-2.1"
    if ((Test-Path $DepsGradle) -and (Test-Path $gradleModules)) {
        $text = Get-Content $DepsGradle -Raw -Encoding UTF8
        $matches = [regex]::Matches($text, '"([^":]+):([^":]+):([^":]+)(?::([^"]+))?"')
        foreach ($m in $matches) {
            $group = $m.Groups[1].Value
            $artifact = $m.Groups[2].Value
            $version = $m.Groups[3].Value
            $classifier = $m.Groups[4].Value
            $dir = Join-Path (Join-Path (Join-Path $gradleModules $group) $artifact) $version
            if (-not (Test-Path $dir)) { continue }
            $pattern = if ($classifier) { "$artifact-$version-$classifier.jar" } else { "$artifact-$version.jar" }
            $jar = Get-ChildItem $dir -Recurse -Filter $pattern -ErrorAction SilentlyContinue | Select-Object -First 1
            if ($jar) { $entries.Add($jar.FullName) }
        }
    }

    $cacheDir = Split-Path $CacheFile
    if (-not (Test-Path $cacheDir)) { New-Item -ItemType Directory -Path $cacheDir | Out-Null }
    $cp = $entries -join ";"
    Set-Content -Path $CacheFile -Value $cp -Encoding UTF8 -NoNewline
    return $cp
}

$needRebuild = (-not (Test-Path $CacheFile)) -or ((Get-Item $DepsGradle).LastWriteTime -gt (Get-Item $CacheFile).LastWriteTime)
$cp = if ($needRebuild) { Build-Classpath } else { Get-Content $CacheFile -Raw -Encoding UTF8 }

$javapArgs = @("-cp", $cp, "-p")
if ($Bytecode) { $javapArgs += "-c" }
$javapArgs += $ClassName

$out = & javap @javapArgs 2>&1
if ($LASTEXITCODE -ne 0) {
    # 缓存过期或依赖变更时自动重建一次重试
    $cp = Build-Classpath
    $javapArgs[1] = $cp
    $out = & javap @javapArgs 2>&1
    if ($LASTEXITCODE -ne 0) {
        $out | ForEach-Object { Write-Error $_ }
        exit $LASTEXITCODE
    }
}

if ([string]::IsNullOrWhiteSpace($Filter)) {
    $out
} elseif ($Bytecode) {
    $out | Select-String -Pattern $Filter -Context 0, $ContextLines
} else {
    $out | Select-String -Pattern $Filter
}
