[CmdletBinding()]
param(
    [string]$FfmpegPath,
    [string]$FfprobePath
)

$ErrorActionPreference = 'Stop'
$repository = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).ProviderPath

function Resolve-VideoExecutable([string]$Name, [string]$ConfiguredPath, [string]$Parameter) {
    if (-not $ConfiguredPath) {
        $application = Get-Command -Name $Name -CommandType Application -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if (-not $application) {
            throw "$Name was not found on PATH. Supply an absolute path with -$Parameter."
        }
        $ConfiguredPath = $application.Source
    }

    # Reject drive-relative and root-relative paths, which depend on the caller's location.
    if ($ConfiguredPath -notmatch '^(?:[A-Z]:[/\\]|\\\\[^\\]+\\[^\\]+\\)' -or
            -not [System.IO.File]::Exists($ConfiguredPath) -or
            [System.IO.Path]::GetExtension($ConfiguredPath) -ine '.exe') {
        throw "-$Parameter must point to an existing .exe file using an absolute path."
    }
    return (Get-Item -LiteralPath $ConfiguredPath).FullName
}

function Assert-PortFree([string]$Value, [string]$Setting, [bool]$Management = $false) {
    $port = 0
    $minimum = if ($Management) { -1 } else { 0 }
    if (-not [int]::TryParse($Value, [ref]$port) -or $port -lt $minimum -or $port -gt 65535) {
        throw "$Setting must specify a valid TCP port."
    }
    if ($port -gt 0 -and $port -in $listeningPorts) {
        throw "TCP port $port ($Setting) is already in use. Stop your existing InviteMagic instance or select a free port."
    }
}

$exitCode = 1
try {
    $videoEnvironment = @{
        APP_VIDEO_ENABLED = 'true'
        APP_VIDEO_FFMPEG  = Resolve-VideoExecutable 'ffmpeg.exe' $FfmpegPath 'FfmpegPath'
        APP_VIDEO_FFPROBE = Resolve-VideoExecutable 'ffprobe.exe' $FfprobePath 'FfprobePath'
    }

    $listeningPorts = [System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().
        GetActiveTcpListeners().Port
    $httpPort = if ($env:SERVER_PORT) { $env:SERVER_PORT } else { '8080' }
    Assert-PortFree $httpPort 'SERVER_PORT'
    if ($env:MANAGEMENT_SERVER_PORT) {
        Assert-PortFree $env:MANAGEMENT_SERVER_PORT 'MANAGEMENT_SERVER_PORT' $true
    } elseif ($env:SPRING_PROFILES_ACTIVE -split '\s*,\s*' -contains 'storage-production') {
        Assert-PortFree '8081' 'storage-production management port' $true
    }

    $savedEnvironment = @{}
    foreach ($name in $videoEnvironment.Keys) {
        $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    }

    Push-Location -LiteralPath $repository
    try {
        foreach ($name in $videoEnvironment.Keys) {
            [Environment]::SetEnvironmentVariable($name, $videoEnvironment[$name], 'Process')
        }
        # Let the script return Maven's exit code even if PowerShell 7 treats native failures as errors.
        $PSNativeCommandUseErrorActionPreference = $false
        & '.\mvnw.cmd' spring-boot:run
        $exitCode = $LASTEXITCODE
    } finally {
        try {
            foreach ($name in $savedEnvironment.Keys) {
                if ($null -eq $savedEnvironment[$name]) {
                    Remove-Item -LiteralPath "Env:$name" -ErrorAction SilentlyContinue
                } else {
                    [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
                }
            }
        } finally {
            Pop-Location
        }
    }
} catch {
    Write-Error -Message $_.Exception.Message -ErrorAction Continue
}
exit $exitCode
