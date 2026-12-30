# Build with JDK 17 (x64). WiX is downloaded only for packaging.
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
& .\gradlew.bat windowsInput
if ($LASTEXITCODE) { throw 'Gradle build failed' }
$tools = Join-Path $PSScriptRoot 'build\tools'
New-Item -ItemType Directory -Force $tools | Out-Null
$zip = Join-Path $tools 'wix.zip'
if (!(Test-Path $zip)) {
    Invoke-WebRequest 'https://github.com/wixtoolset/wix3/releases/download/wix3141rtm/wix314-binaries.zip' -OutFile $zip
}
if ((Get-FileHash $zip).Hash -ne '6AC824E1642D6F7277D0ED7EA09411A508F6116BA6FAE0AA5F2C7DAA2FF43D31') {
    throw 'Unexpected WiX archive'
}
Expand-Archive $zip "$tools\wix" -Force
$env:Path = "$tools\wix;$env:Path"
# Wrap the original 32x32 PNG in an ICO directory without resampling it.
$png = [IO.File]::ReadAllBytes("$PSScriptRoot\src\main\resources\pomeranian-dark.png")
$icon = "$tools\Darcy.ico"
[byte[]]$header = 0,0,1,0,1,0,32,32,0,0,1,0,32,0
[IO.File]::WriteAllBytes($icon, ($header + [BitConverter]::GetBytes($png.Length) + [BitConverter]::GetBytes(22) + $png))
# Extend the JDK template so jpackage keeps managing upgrades and uninstall.
$resources = Join-Path $tools 'resources'
New-Item -ItemType Directory -Force $resources | Out-Null
& "$env:JAVA_HOME\bin\jmod.exe" extract --dir "$tools\jdk" "$env:JAVA_HOME\jmods\jdk.jpackage.jmod"
if ($LASTEXITCODE) { throw 'Cannot read JDK packaging templates' }
$template = Get-Content "$tools\jdk\classes\jdk\jpackage\internal\resources\main.wxs" -Raw
$marker = '<UIRef Id="JpUI"/>'
if (!$template.Contains($marker)) { throw 'Expected JDK 17 WiX template' }
$wizard = (Get-Content installer/wizard.wxi -Raw) -replace '(?s)^.*?<Include[^>]*>|</Include>.*$', ''
$template.Replace($marker, $marker + $wizard) | Set-Content "$resources\main.wxs" -Encoding utf8
$jar = Get-Item build/windows/input/darcy-veterinary-*.jar
$version = $jar.BaseName.Substring('darcy-veterinary-'.Length)
& "$env:JAVA_HOME\bin\jpackage.exe" --type msi --name 'Darcy Vet' --vendor 'Darcy Vet' `
    --app-version $version --dest build/installer --input build/windows/input `
    --main-jar $jar.Name --main-class darcy.veterinary.presentation.desktop.DesktopMainKt `
    --java-options '-Ddarcy.windows.portfolio=true' --icon $icon `
    --add-modules 'java.se,jdk.unsupported,jdk.crypto.ec,jdk.localedata,jdk.charsets,jdk.zipfs' `
    --win-per-user-install --win-dir-chooser --win-menu --win-menu-group "Darcy Vet" --win-shortcut --win-shortcut-prompt --resource-dir $resources --win-upgrade-uuid '953fd9ea-2882-4d53-b5c4-87a8b8460401'
if ($LASTEXITCODE) { throw 'Windows packaging failed' }
# GitHub's latest-release download URL needs a stable asset name.
Copy-Item -LiteralPath "build/installer/Darcy Vet-$version.msi" -Destination 'build/installer/Darcy-Vet-Windows-x64.msi' -Force
