$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
$compiler = Join-Path ${env:ProgramFiles(x86)} 'Inno Setup 6\ISCC.exe'
if (!(Test-Path $compiler)) { throw 'Inno Setup 6 is required; install it from the official website.' }
& $compiler 'packaging\windows\RealismLite.iss'
if ($LASTEXITCODE -ne 0) { throw 'Inno Setup compilation failed' }
