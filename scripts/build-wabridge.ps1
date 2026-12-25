# Compila whatsmeow (Go) como librería Android (.aar) con gomobile.
# Requisitos: Go 1.26+, Android SDK y NDK r26+ (ANDROID_HOME / ANDROID_NDK_HOME), JDK 17.
# Uso:  powershell -ExecutionPolicy Bypass -File scripts\build-wabridge.ps1
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk" }
if (-not $env:ANDROID_NDK_HOME) {
    $ndk = Get-ChildItem "$env:ANDROID_HOME\ndk" -Directory | Sort-Object Name -Descending | Select-Object -First 1
    if (-not $ndk) { throw "No se encontró el NDK. Instálalo desde Android Studio > SDK Manager > SDK Tools > NDK." }
    $env:ANDROID_NDK_HOME = $ndk.FullName
}
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr" }
$env:Path = "$env:JAVA_HOME\bin;$env:USERPROFILE\go\bin;C:\Program Files\Go\bin;$env:Path"

if (-not (Get-Command gomobile -ErrorAction SilentlyContinue)) {
    go install golang.org/x/mobile/cmd/gomobile@latest
    go install golang.org/x/mobile/cmd/gobind@latest
    gomobile init
}

Push-Location "$root\waclient-go-wrapper"
try {
    go mod tidy
    gomobile bind -target="android/arm64,android/arm,android/amd64" -androidapi 26 -javapkg com.replyai `
        -o "$root\features\waclient\libs\wabridge.aar" ./wabridge
} finally { Pop-Location }
Write-Host "OK -> features\waclient\libs\wabridge.aar"
