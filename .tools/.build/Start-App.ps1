<#
.SYNOPSIS
포터블 Android SDK 에뮬레이터를 시작하고 빌드된 APK를 설치한 뒤 앱을 실행합니다.
.DESCRIPTION
-EmulatorOnly를 지정하면 AVD 시작까지만 수행합니다. -NoWindow로 화면 없이 실행할 수 있습니다.
#>
param(
    [ValidateSet('auto', 'host', 'software', 'swiftshader')][string]$Gpu = 'auto',
    [string]$DnsServer,
    [ValidateRange(1, 1800)][int]$TimeoutSeconds = 180,
    [switch]$EmulatorOnly,
    [switch]$NoWindow
)
. "$PSScriptRoot/Environment.ps1"
if (-not $EmulatorOnly -and -not $PortableProject.ApplicationId) {
    throw '.tools/.build/Project.psd1의 ApplicationId에 새 앱 패키지명을 지정하세요.'
}

<# ADB 명령을 표준 오류로 중단하지 않고 실행해 출력과 종료 코드를 반환합니다. #>
function Invoke-Adb {
    param([string[]]$Arguments)
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $output = & "$env:ANDROID_HOME/platform-tools/adb.exe" @Arguments 2>&1
        return [pscustomobject]@{ Output = $output; ExitCode = $LASTEXITCODE }
    } finally {
        $ErrorActionPreference = $prev
    }
}

<# 포터블 AVD를 생성·갱신하고 실행 중이 아니면 시작합니다. #>
function Start-PortableEmulator {
    param([string]$GpuMode, [string]$Dns, [bool]$HideWindow)
    $emulator = "$env:ANDROID_HOME/emulator/emulator.exe"
    $avdManager = "$env:ANDROID_HOME/cmdline-tools/latest/bin/avdmanager.bat"
    $image = "system-images;android-$($PortableProject.ApiLevel);google_apis;x86_64"
    $avdName = $PortableProject.AvdName
    $device = "emulator-$($PortableProject.EmulatorPort)"
    if (-not (Test-Path -LiteralPath $emulator) -or -not (Test-Path "$env:ANDROID_HOME/system-images/android-$($PortableProject.ApiLevel)/google_apis/x86_64/system.img")) {
        throw '.tools/.build/Setup.ps1 -Emulator를 먼저 실행하세요.'
    }

    $ErrorActionPreference = 'Continue'
    & $emulator -accel-check 2>&1 | Tee-Object -FilePath "$LogRoot/acceleration.log" | Select-Object -Last 15
    $accelExit = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($accelExit -ne 0) { throw "가상화 가속을 사용할 수 없습니다. $LogRoot/acceleration.log를 확인하세요." }

    $avdPath = Join-Path $env:ANDROID_AVD_HOME "$avdName.avd"
    if (-not (Test-Path "$avdPath/config.ini")) {
        $ErrorActionPreference = 'Continue'
        'no' | & $avdManager create avd --name $avdName --package $image --path $avdPath 2>&1 | Select-Object -Last 15
        $avdExit = $LASTEXITCODE
        $ErrorActionPreference = 'Stop'
        if ($avdExit -ne 0) { throw 'AVD 생성에 실패했습니다.' }
    }

    # AVD 사용자 데이터는 유지하고 PC 이동으로 달라진 등록 경로만 갱신합니다.
    [IO.File]::WriteAllLines((Join-Path $env:ANDROID_AVD_HOME "$avdName.ini"), @('avd.ini.encoding=UTF-8', "path=$avdPath", "target=android-$($PortableProject.ApiLevel)"), [Text.UTF8Encoding]::new($false))
    # 기존 AVD의 GPU 비활성화도 해제합니다. auto는 호스트 환경에 따라 렌더러를 선택합니다.
    $configPath = Join-Path $avdPath 'config.ini'
    $configLines = @(Get-Content -LiteralPath $configPath | Where-Object { $_ -notmatch '^hw\.gpu\.(enabled|mode)\s*=' })
    [IO.File]::WriteAllLines($configPath, $configLines + @('hw.gpu.enabled=yes', "hw.gpu.mode=$GpuMode"), [Text.UTF8Encoding]::new($false))

    $startServer = Invoke-Adb @('start-server')
    $startServer.Output | Select-Object -Last 8
    if ($startServer.ExitCode -ne 0) { throw 'ADB 시작에 실패했습니다.' }

    $running = (Invoke-Adb @('devices')).Output
    if ($running -match "^$([regex]::Escape($device))\s+(device|offline)") {
        Write-Output "$avdName 기기가 실행 또는 부팅 중입니다. 변경한 GPU·창 옵션은 종료 후 재실행하면 적용됩니다."
        return
    }

    $arguments = @('-avd', $avdName, '-port', [string]$PortableProject.EmulatorPort, '-no-audio', '-no-snapshot', '-no-boot-anim', '-gpu', $GpuMode)
    $windowStyle = 'Normal'
    if ($HideWindow) {
        $windowStyle = 'Hidden'
        $arguments += '-no-window'
    }
    # VPN 등으로 자동 DNS가 실패할 때만 에뮬레이터의 DNS를 별도로 지정합니다.
    if ($Dns) { $arguments += @('-dns-server', $Dns) }
    $process = Start-Process -FilePath $emulator -ArgumentList $arguments -WindowStyle $windowStyle `
        -RedirectStandardOutput "$LogRoot/emulator.out.log" -RedirectStandardError "$LogRoot/emulator.err.log" -PassThru
    Write-Output "에뮬레이터 시작: PID $($process.Id), GPU $GpuMode, adb 장치 $device"
}

Start-PortableEmulator -GpuMode $Gpu -Dns $DnsServer -HideWindow:$NoWindow
if ($EmulatorOnly) { return }

$device = "emulator-$($PortableProject.EmulatorPort)"
$deadline = (Get-Date).AddSeconds($TimeoutSeconds)
$booted = $false
Write-Output '에뮬레이터 부팅을 기다립니다.'
while ((Get-Date) -lt $deadline) {
    # ADB 연결만으로는 앱 실행 준비가 되지 않으므로 Android 부팅 완료를 확인합니다.
    $boot = Invoke-Adb @('-s', $device, 'shell', 'getprop', 'sys.boot_completed')
    if ($boot.ExitCode -eq 0 -and ($boot.Output -join '').Trim() -eq '1') { $booted = $true; break }
    Start-Sleep -Seconds 2
}
if (-not $booted) { throw "에뮬레이터 부팅 대기 시간 초과 ($TimeoutSeconds 초). $LogRoot/emulator.err.log를 확인하세요." }

# ABI 통합 APK도 설치할 수 있도록 x86_64 파일을 먼저 고르고, 없으면 최신 APK를 사용합니다.
$apk = Get-ChildItem (Join-Path $ProjectRoot $PortableProject.ApkDirectory) -Filter '*.apk' -ErrorAction SilentlyContinue |
    Sort-Object @{ Expression = { $_.Name -like '*x86_64*' }; Descending = $true }, @{ Expression = { $_.LastWriteTime }; Descending = $true } |
    Select-Object -First 1
if ($apk) {
    Write-Output "APK 설치: $($apk.Name)"
    $install = Invoke-Adb @('-s', $device, 'install', '-r', $apk.FullName)
    $install.Output | Select-Object -Last 8
    if ($install.ExitCode -ne 0) { throw 'APK 설치에 실패했습니다. 기존 앱 데이터는 유지합니다.' }
}

# 설치된 앱의 런처를 조회하여 플러그인 진입점 변경도 그대로 반영합니다.
$resolved = Invoke-Adb @('-s', $device, 'shell', 'cmd', 'package', 'resolve-activity', '--brief', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', $PortableProject.ApplicationId)
$component = $resolved.Output | ForEach-Object { "$_".Trim() } |
    Where-Object { $_ -match ('^' + [regex]::Escape($PortableProject.ApplicationId) + '/[A-Za-z0-9_.$]+$') } |
    Select-Object -Last 1
if ($resolved.ExitCode -ne 0 -or -not $component) {
    $resolved.Output | Select-Object -Last 10
    throw '설치된 앱의 런처를 찾지 못했습니다. ApplicationId와 APK 설치 상태, Manifest의 런처 설정을 확인하세요.'
}

$launch = Invoke-Adb @('-s', $device, 'shell', 'am', 'start', '-W', '-n', $component)
$launch.Output | Select-Object -Last 10
# am은 앱이 없을 때 종료 코드 0을 반환할 수도 있으므로 오류 메시지도 검사합니다.
if ($launch.ExitCode -ne 0 -or ($launch.Output -join "`n") -match '(?m)^Error|Exception') {
    throw "앱 실행에 실패했습니다 ($component). 위의 ADB 오류 메시지를 확인하세요."
}
Write-Output "$($PortableProject.ApplicationId) 앱 실행 완료."
