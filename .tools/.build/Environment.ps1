<#
.SYNOPSIS
현재 프로젝트 위치를 기준으로 포터블 도구 경로를 설정합니다. 시스템 환경 변수는 변경하지 않습니다.
#>
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$BuildRoot = $PSScriptRoot
# .tools/.build 기준 두 단계 상위가 프로젝트 루트입니다.
$ProjectRoot = Split-Path -Parent (Split-Path -Parent $BuildRoot)
# 프로젝트 설정은 한 파일에서 읽고 생성 자료는 공용 로컬 폴더에 둡니다.
$PortableProject = Import-PowerShellDataFile -LiteralPath (Join-Path $BuildRoot 'Project.psd1')
# 기존 API 35 가상 기기를 유지하고 컴파일 플랫폼만 Gradle 설정과 맞춥니다.
$sdkSetting = Select-String -LiteralPath (Join-Path $ProjectRoot 'gradle.properties') -Pattern '^seal\.compileSdk=(\d+)$'
if (@($sdkSetting).Count -ne 1) { throw 'gradle.properties의 seal.compileSdk 설정을 확인하세요.' }
$CompileSdk = $sdkSetting.Matches[0].Groups[1].Value
$LogRoot = Join-Path $BuildRoot $PortableProject.LogDirectory
$env:JAVA_HOME = Join-Path $BuildRoot 'tools/jdk'
$env:ANDROID_HOME = Join-Path $BuildRoot 'tools/android-sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = Join-Path $BuildRoot 'gradle-cache'
$env:ANDROID_USER_HOME = Join-Path $BuildRoot $PortableProject.AndroidUserDirectory
$env:ANDROID_AVD_HOME = Join-Path $BuildRoot $PortableProject.AvdDirectory
$env:TEMP = Join-Path $BuildRoot $PortableProject.TempDirectory
$env:TMP = $env:TEMP
$env:PATH = "$env:JAVA_HOME/bin;$env:ANDROID_HOME/platform-tools;$env:ANDROID_HOME/emulator;$env:PATH"
New-Item -ItemType Directory -Force -Path $LogRoot, $env:ANDROID_USER_HOME, $env:ANDROID_AVD_HOME, $env:TEMP | Out-Null

# 새 체크아웃에서도 SDK 경로를 기록하고 기존 다른 설정은 유지합니다.
$properties = Join-Path $ProjectRoot 'local.properties'
$sdkValue = -join ($env:ANDROID_HOME.ToCharArray() | ForEach-Object {
    if ([int]$_ -gt 127) { '\u{0:x4}' -f [int]$_ }
    elseif ($_ -eq '\' -or $_ -eq ':') { '\' + $_ }
    else { [string]$_ }
})
$lines = @()
if (Test-Path -LiteralPath $properties) {
    $lines = @(Get-Content -LiteralPath $properties -Encoding UTF8 | Where-Object { $_ -notmatch '^\s*sdk\.dir\s*=' })
}
[IO.File]::WriteAllLines($properties, @($lines) + "sdk.dir=$sdkValue", [Text.UTF8Encoding]::new($false))
