# Run after installing to verify both per-user shortcuts against the actual executable.
$ErrorActionPreference = 'Stop'
$apps = @(Get-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*','HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*' |
    Where-Object { $_.DisplayName -eq 'Darcy Vet' -and $_.InstallLocation })
if ($apps.Count -ne 1) { throw 'Expected one registered Darcy Vet installation' }
$expected = Join-Path $apps[0].InstallLocation 'Darcy Vet.exe'
if (!(Test-Path -LiteralPath $expected -PathType Leaf)) { throw "Missing $expected" }
$shell = New-Object -ComObject WScript.Shell
$links = @(
    (Join-Path ([Environment]::GetFolderPath('DesktopDirectory')) 'Darcy Vet.lnk')
    (Join-Path ([Environment]::GetFolderPath('Programs')) 'Darcy Vet\Darcy Vet.lnk')
)
foreach ($path in $links) {
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing shortcut $path" }
    $link = $shell.CreateShortcut($path)
    if ($link.TargetPath -ne $expected) { throw "Unexpected target for $path" }
    Write-Output "$path -> $expected"
}
