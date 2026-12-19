param([string]$Task = "assembleDebug")
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:PATH = "$env:USERPROFILE\.cargo\bin;$env:LOCALAPPDATA\Android\Sdk\cmake\3.31.6\bin;$env:PATH"
Set-Location $PSScriptRoot
# the dictionary sources have Chinese file names; the generated .bat files are UTF-8
chcp 65001 > $null
& .\build-dict.ps1 *> build-clip.log
Set-Location $PSScriptRoot
.\gradlew.bat ":app:$Task" --console=plain -x buildChewingData -x deleteStaleChewingData *>> build-clip.log
"EXIT $LASTEXITCODE" | Add-Content build-clip.log
Get-Content build-clip.log -Tail 30
