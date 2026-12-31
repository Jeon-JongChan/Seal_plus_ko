<#
.SYNOPSIS
포터블 도구로 앱 APK를 빌드합니다.
#>
param([switch]$Offline, [Parameter(ValueFromRemainingArguments=$true)][string[]]$Tasks)
. "$PSScriptRoot/Environment.ps1"
if (-not (Test-Path "$env:JAVA_HOME/bin/javac.exe") -or -not (Test-Path "$env:ANDROID_HOME/platforms/android-$CompileSdk/android.jar")) {
    if ($Offline) { throw '오프라인 환경에 도구가 없습니다. .tools/.build/Setup.ps1을 먼저 실행하세요.' }
    & "$PSScriptRoot/Setup.ps1"
}
if ((Test-Path "$PSScriptRoot/native/rife/Build.ps1") -and -not (Test-Path "$PSScriptRoot/runtime/rife/jniLibs/arm64-v8a/libseal_rife.so")) {
    if ($Offline) { throw 'RIFE JNI가 없습니다. .tools/.build/native/rife/Build.ps1을 먼저 실행하세요.' }
    & "$PSScriptRoot/native/rife/Build.ps1"
}
if (-not $Tasks) {
    # 실기기와 x86_64 에뮬레이터에서 함께 설치할 수 있는 디버그 APK 하나를 만들고 명시한 작업은 그대로 둡니다.
    $Tasks = @($PortableProject.BuildTask, '-PnoSplits', '-PABI_FILTERS=arm64-v8a;x86_64')
}
# 다른 실행 권한으로 시작한 데몬을 재사용하지 않으며 프로젝트 캐시는 .tools 아래에 둡니다.
$options = @('--no-daemon', '--console=plain', '--max-workers=2', '-Pkotlin.compiler.execution.strategy=in-process', '--project-cache-dir', "$ProjectRoot/.tools/gradle-project-cache")
if ($Offline) { $options += '--offline' }
<#
.SYNOPSIS
Configuration Cache 재사용 시 루트 build/에 생성되는 Gradle Problems 리포트를 .tools/build/root로 옮기고 빈 디렉터리를 정리합니다.
#>
function Move-GradleProblemsReport {
    param([string]$Root)
    $strayProblems = Join-Path $Root 'build\reports\problems'
    if (-not (Test-Path -LiteralPath $strayProblems)) { return }
    $targetProblems = Join-Path $Root '.tools\build\root\reports\problems'
    New-Item -ItemType Directory -Path $targetProblems -Force | Out-Null
    Get-ChildItem -LiteralPath $strayProblems -Force -ErrorAction SilentlyContinue | ForEach-Object {
        Move-Item -LiteralPath $_.FullName -Destination (Join-Path $targetProblems $_.Name) -Force
    }
    foreach ($dir in @($strayProblems, (Join-Path $Root 'build\reports'), (Join-Path $Root 'build'))) {
        if ((Test-Path -LiteralPath $dir) -and -not (Get-ChildItem -LiteralPath $dir -Force -ErrorAction SilentlyContinue)) {
            Remove-Item -LiteralPath $dir -Force
        }
    }
}

Push-Location $ProjectRoot
try {
    $ErrorActionPreference = 'Continue'
    $buildStartedUtc = [DateTime]::UtcNow
    & "$ProjectRoot/gradlew.bat" @Tasks @options 2>&1 | Tee-Object -FilePath "$LogRoot/build.log" | Select-Object -Last 30
    $buildExitCode = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($buildExitCode -ne 0) { throw "Gradle 실패 ($buildExitCode). $LogRoot/build.log를 확인하세요." }
    # 이번 빌드에서 갱신한 APK·AAB만 결과로 표시합니다.
    $outputs = @(Get-ChildItem -LiteralPath "$ProjectRoot/.tools/build/app/outputs" -Recurse -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Extension -in '.apk', '.aab' -and $_.LastWriteTimeUtc -ge $buildStartedUtc })
    $outputs | ForEach-Object { Write-Host "빌드 결과: $($_.FullName)" }
    if (-not $outputs) { Write-Host '새로 생성된 APK가 없습니다. 변경 없는 작업의 기존 결과는 해당 출력 폴더에서 확인하세요.' }
} finally {
    Move-GradleProblemsReport -Root $ProjectRoot
    Pop-Location
}
