$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$paths = Get-Content -Raw (Join-Path $PSScriptRoot 'paths.json') | ConvertFrom-Json
foreach ($externalRoot in @($paths.toolsRoot, $paths.ownToolsRoot, $paths.buildRoot)) {
    if (![IO.Path]::IsPathFullyQualified($externalRoot)) { throw 'Polun tulee olla absoluuttinen.' }
    $resolvedRoot = [IO.Path]::GetFullPath($externalRoot).TrimEnd('\', '/')
    if ($resolvedRoot -eq $projectRoot -or $resolvedRoot.StartsWith($projectRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { throw 'Työkalut ja tulokset eivät saa sijaita lähdepuussa.' }
}
$env:JAVA_HOME = Join-Path $paths.toolsRoot 'jdk/jdk-17.0.20.1+1'
$env:ANDROID_HOME = Join-Path $paths.toolsRoot 'android-sdk'
$env:ANDROID_USER_HOME = Join-Path $paths.buildRoot 'android-user'
$env:GRADLE_USER_HOME = Join-Path $paths.buildRoot 'gradle-home'
$env:PATH = "$env:JAVA_HOME/bin;$env:PATH"
New-Item -ItemType Directory -Force $env:ANDROID_USER_HOME, $env:GRADLE_USER_HOME | Out-Null
Push-Location $projectRoot
try {
    & (Join-Path $paths.toolsRoot 'gradle-9.7.0/bin/gradle.bat') --project-cache-dir (Join-Path $paths.buildRoot 'project-cache') "-Pkotlin.project.persistent.dir=$(Join-Path $paths.buildRoot 'kotlin')" @args
    if ($LASTEXITCODE -ne 0) { throw "Gradle epäonnistui: $LASTEXITCODE" }
} finally { Pop-Location }
