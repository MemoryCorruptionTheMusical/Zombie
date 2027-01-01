[CmdletBinding()]
param(
    [string]$JavaHome = $env:JAVA_HOME,
    [switch]$SkipSubmission
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot

if (-not $JavaHome -and $env:OS -eq 'Windows_NT') {
    # Already-open terminals may not have inherited a newly persisted JAVA_HOME.
    $JavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
    if (-not $JavaHome) { $JavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Machine') }
}
if (-not $JavaHome) {
    $javacCommand = Get-Command javac -ErrorAction SilentlyContinue
    if (-not $javacCommand) {
        throw 'No JDK found. Install JDK 21 or newer and set JAVA_HOME, or pass -JavaHome.'
    }
    $candidate = Split-Path $javacCommand.Source -Parent
    if ((Split-Path $candidate -Leaf) -ieq 'bin' -and (Test-Path -LiteralPath (Join-Path (Split-Path $candidate -Parent) 'bin/java.exe'))) {
        $JavaHome = Split-Path $candidate -Parent
    } else {
        throw "javac on PATH is a launcher shim, not a JDK bin directory: $($javacCommand.Source). Set JAVA_HOME or pass -JavaHome."
    }
}

$windows = ($env:OS -eq 'Windows_NT') -or $IsWindows
$exe = if ($windows) { '.exe' } else { '' }
$javac = Join-Path $JavaHome "bin/javac$exe"
$jar = Join-Path $JavaHome "bin/jar$exe"
if (-not (Test-Path -LiteralPath $javac) -or -not (Test-Path -LiteralPath $jar)) {
    throw "Not a JDK: $JavaHome"
}

$build = Join-Path $root 'build'
$dist = Join-Path $root 'dist'
$libs = @(Get-ChildItem -LiteralPath (Join-Path $root 'lib') -Filter '*.jar' | Sort-Object Name)
$classpath = ($libs.FullName -join [IO.Path]::PathSeparator)

foreach ($dir in @($build, $dist)) {
    if (Test-Path -LiteralPath $dir) { Remove-Item -LiteralPath $dir -Recurse -Force }
}
$classes = Join-Path $build 'classes'
$meta = Join-Path $build 'meta'
New-Item -ItemType Directory -Path $classes, $meta -Force | Out-Null

# Manifest Class-Path is relative to the JAR, so the runtime layout stays portable.
$manifest = @(
    'Manifest-Version: 1.0'
    ('Class-Path: ' + (($libs | ForEach-Object { "lib/$($_.Name)" }) -join ' '))
)
$manifestPath = Join-Path $meta 'runtime.mf'
Set-Content -LiteralPath $manifestPath -Value $manifest -Encoding ascii

$sources = @(Get-ChildItem -LiteralPath (Join-Path $root 'src/main/java') -Recurse -Filter '*.java' |
    Sort-Object FullName | ForEach-Object { $_.FullName })
Write-Host 'Compiling Zombie Core...'
& $javac --release 21 -encoding UTF-8 -cp $classpath -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Core compilation failed.' }
& $jar --create --file (Join-Path $build 'core.jar') --manifest $manifestPath --main-class zombie.Main -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'Core packaging failed.' }

if (-not $SkipSubmission) {
    $submissionClasses = Join-Path $build 'submission'
    New-Item -ItemType Directory -Path $submissionClasses -Force | Out-Null
    $submissionSources = @(Get-ChildItem -LiteralPath (Join-Path $root 'tools/submission') -Filter '*.java' |
        Sort-Object Name | ForEach-Object { $_.FullName })
    Write-Host 'Compiling BigBrother submission helper...'
    & $javac --release 21 -encoding UTF-8 -cp $classpath -d $submissionClasses @submissionSources
    if ($LASTEXITCODE -ne 0) { throw 'Submission compilation failed.' }
    & $jar --create --file (Join-Path $build 'submit.jar') --manifest $manifestPath --main-class SubmitLogs -C $submissionClasses .
    if ($LASTEXITCODE -ne 0) { throw 'Submission packaging failed.' }
}

# Stage a clean, runnable distribution. Nothing here is required to build from source.
$stage = Join-Path $dist 'Zombie'
$stageLib = Join-Path $stage 'lib'
New-Item -ItemType Directory -Path $stageLib -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $build 'core.jar') -Destination $stage
foreach ($lib in $libs) { Copy-Item -LiteralPath $lib.FullName -Destination $stageLib }
Copy-Item -LiteralPath (Join-Path $root 'lib/licenses') -Destination (Join-Path $stage 'licenses') -Recurse
Copy-Item -LiteralPath (Join-Path $root 'docs') -Destination (Join-Path $stage 'docs') -Recurse
Copy-Item -LiteralPath (Join-Path $root 'packaging/Zombie.cmd') -Destination $stage
Copy-Item -LiteralPath (Join-Path $root 'packaging/launch-profiles') -Destination $stage -Recurse
Copy-Item -LiteralPath (Join-Path $root 'README.md'), (Join-Path $root 'LICENSE'), (Join-Path $root 'THIRD-PARTY-NOTICES.md') -Destination $stage
if (-not $SkipSubmission) {
    Copy-Item -LiteralPath (Join-Path $build 'submit.jar') -Destination $stage
    Copy-Item -LiteralPath (Join-Path $root 'packaging/Submit Logs.cmd') -Destination $stage
}

Write-Host "Built $(Join-Path $stage 'core.jar')"
Write-Host "Distribution staged in $stage"
