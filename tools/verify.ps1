param(
    [ValidateSet('Fast', 'Test', 'Full')]
    [string]$Mode = 'Full',
    [string]$BuildDir,
    [string]$KeystorePath
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent

function Test-InsideOneDrive([string]$Path) {
    return [bool]($Path -and ($Path -match '(^|[\\/])OneDrive([\\/]|$)'))
}

function Get-JavaMajorVersion([string]$JavaHome) {
    if (!$JavaHome) { return 0 }
    $javaExe = Join-Path $JavaHome 'bin\java.exe'
    if (!(Test-Path -LiteralPath $javaExe -PathType Leaf)) { return 0 }
    $releaseFile = Join-Path $JavaHome 'release'
    if (Test-Path -LiteralPath $releaseFile -PathType Leaf) {
        $match = Select-String -LiteralPath $releaseFile -Pattern '^JAVA_VERSION="(\d+)' | Select-Object -First 1
        if ($match) { return [int]$match.Matches[0].Groups[1].Value }
    }
    return 0
}

$originalJavaHome = $env:JAVA_HOME
$originalGradleUserHome = $env:GRADLE_USER_HOME
Push-Location $root
try {
    Write-Output '==> Checking project layout, docs, scripts, and data'
    & (Join-Path $PSScriptRoot 'check_project.ps1')

    Write-Output '==> Running offline release-tool tests'
    & (Join-Path $PSScriptRoot 'test_release_tools.ps1')

    Write-Output '==> Running offline Python parser tests'
    $python = Get-Command python -ErrorAction SilentlyContinue
    if (!$python) { throw 'Python 3 was not found on PATH.' }
    & $python.Source -B -m unittest discover -s tools -p 'test_*.py'
    if ($LASTEXITCODE -ne 0) {
        throw "Python unit tests failed (exit code $LASTEXITCODE). Ensure beautifulsoup4 is installed."
    }

    if ($Mode -eq 'Fast') {
        Write-Output 'Fast verification passed.'
        return
    }

    $studioJbr = 'C:\Program Files\Android\Android Studio\jbr'
    if ((Get-JavaMajorVersion $env:JAVA_HOME) -lt 17) {
        if ((Get-JavaMajorVersion $studioJbr) -ge 17) {
            $env:JAVA_HOME = $studioJbr
        } else {
            throw 'JDK 17+ (recommended JDK 21) not found. Set JAVA_HOME or install Android Studio.'
        }
    }

    $localRoot = if ($env:LOCALAPPDATA) {
        Join-Path $env:LOCALAPPDATA 'NgheKinhThanh1925'
    } else {
        Join-Path ([IO.Path]::GetTempPath()) 'NgheKinhThanh1925'
    }

    if (!$env:GRADLE_USER_HOME -or (Test-InsideOneDrive $env:GRADLE_USER_HOME)) {
        $defaultGradleHome = Join-Path $env:USERPROFILE '.gradle'
        $env:GRADLE_USER_HOME = if ($env:USERPROFILE -and !(Test-InsideOneDrive $defaultGradleHome)) {
            $defaultGradleHome
        } else {
            Join-Path $localRoot 'gradle'
        }
    }

    if (!$BuildDir) { $BuildDir = Join-Path $localRoot 'build' }
    $projectCache = Join-Path $localRoot 'project-cache'
    $kotlinDir = Join-Path $localRoot 'kotlin'

    $gradleArgs = if ($Mode -eq 'Test') {
        @('testDebugUnitTest')
    } else {
        @('testDebugUnitTest', 'lintRelease', 'assembleRelease')
    }
    $gradleArgs += @(
        "--project-cache-dir=$projectCache",
        "-PngheBuildDir=$BuildDir",
        "-Pkotlin.project.persistent.dir=$kotlinDir"
    )

    if (!$KeystorePath -and $env:USERPROFILE) {
        $defaultKeystore = Join-Path $env:USERPROFILE '.android\debug.keystore'
        if (Test-Path -LiteralPath $defaultKeystore -PathType Leaf) {
            $KeystorePath = $defaultKeystore
        }
    }
    if ($KeystorePath) {
        if (!(Test-Path -LiteralPath $KeystorePath -PathType Leaf)) {
            throw "Signing keystore not found: $KeystorePath"
        }
        $gradleArgs += "-PdebugKeystore=$KeystorePath"
    }

    Write-Output "==> Running Gradle ($Mode) with build dir: $BuildDir"
    & (Join-Path $root 'gradlew.bat') @gradleArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle verification failed (exit code $LASTEXITCODE)."
    }

    if ($Mode -eq 'Full') {
        $apk = Join-Path $BuildDir 'outputs\apk\release\app-release.apk'
        Write-Output "Full verification passed. Release APK: $apk"
    } else {
        Write-Output 'Unit test verification passed.'
    }
} finally {
    $env:JAVA_HOME = $originalJavaHome
    $env:GRADLE_USER_HOME = $originalGradleUserHome
    Pop-Location
}
