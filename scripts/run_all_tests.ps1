$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)

Write-Host "=== 1. Deterministic Backend Pytest Suite (NO AI / NO ML) ===" -ForegroundColor Cyan
Set-Location $Root
& "$Root\.venv\Scripts\python.exe" -m pytest backend\tests\test_backend.py -v

Write-Host "`n=== 2. Municipal Dashboard TypeScript Check & Build ===" -ForegroundColor Cyan
Set-Location "$Root\municipal_dashboard"
npm run build

Write-Host "`n=== 3. Android JUnit Unit Tests & Debug APK Build ===" -ForegroundColor Cyan
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
Set-Location "$Root\android"
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
