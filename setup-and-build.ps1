param([string]$Task = "assembleDebug")
$vs = "C:\Program Files\Microsoft Visual Studio\18\Enterprise"
$vcvars = "$vs\VC\Auxiliary\Build\vcvars64.bat"
if (-not (Test-Path $vcvars)) {
  Write-Host "Installing Visual Studio C++ desktop workload..."
  $p = Start-Process -Wait -PassThru "C:\Program Files (x86)\Microsoft Visual Studio\Installer\setup.exe" -ArgumentList @(
    'modify', '--installPath', "`"$vs`"", '--add', 'Microsoft.VisualStudio.Workload.NativeDesktop',
    '--includeRecommended', '--passive', '--norestart')
  Write-Host "Installer exit code: $($p.ExitCode)"
}
if (-not (Test-Path $vcvars)) { "EXIT vcvars-missing" | Set-Content "$PSScriptRoot\build-clip.log"; return }

# load the MSVC environment into this shell
cmd /c "`"$vcvars`" >nul && set" | ForEach-Object {
  if ($_ -match '^([^=]+)=(.*)$') { Set-Item "env:$($matches[1])" $matches[2] }
}
& "$PSScriptRoot\build-clip.ps1" -Task $Task
