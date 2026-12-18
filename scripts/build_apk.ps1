$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
Set-Location "$Root\android"
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
