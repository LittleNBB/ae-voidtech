#Requires -Version 5.1
<#
.SYNOPSIS
    Launch the Minecraft client/server for development, optionally with a debug port.

.DESCRIPTION
    Changes in Minecraft mod development fall into three classes, and each has a
    completely different activation path:

    +-------------------------------------+---------------------------+------------+
    | What you changed                    | How it takes effect       | Restart?   |
    +-------------------------------------+---------------------------+------------+
    | Method bodies only                  | Debug-run, then Build     | NO         |
    |  (UI coords, colours, logic         |  Project, then close and  |            |
    |   branches, render/init/callbacks)  |  reopen the GUI           |            |
    | Textures / lang / models / JSON     | F3+T in game              | NO         |
    | Add/remove class, field, method;    |                           | YES        |
    |  change signature, registration,    |                           |            |
    |  mixins, events, network packets    |                           |            |
    +-------------------------------------+---------------------------+------------+

    This script covers the first row: it starts `runClient` with a JDWP debug
    port open, so IDEA (or any JDI-capable debugger) can attach and push new
    method bodies into the running JVM.

    IMPORTANT: plain `gradlew runClient` CANNOT hot-swap. Without a debugger the
    JVM rejects every class redefinition. That is why -Debug exists.

.PARAMETER Debug
    Start with JDWP on -Port, suspended until a debugger attaches.
    In IDEA: Run > Attach to Process, or a Remote JVM Debug config on localhost:5005.

.PARAMETER NoSuspend
    Debug mode but do not wait for the debugger (suspend=n). Attach whenever.

.PARAMETER Server
    Start the dedicated server instead of the client.

.PARAMETER Clean
    Kill leftover Minecraft/Gradle JVMs and clear run/logs before starting.
    This project has already been bitten once by a stale process holding
    run/logs/latest.log, which makes startup fail outright.

.PARAMETER Port
    Debug port. Default 5005.

.EXAMPLE
    .\dev-run.ps1
    Plain launch. Use after changing JSON, adding classes, or registrations.

.EXAMPLE
    .\dev-run.ps1 -Debug -Clean
    Debug launch waiting for IDEA. Use when tweaking UI method bodies.

.EXAMPLE
    .\dev-run.ps1 -Server -Clean
    Dedicated server, no GUI.
#>
param(
    [switch]$Debug,
    [switch]$NoSuspend,
    [switch]$Server,
    [switch]$Clean,
    [int]$Port = 5005
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
Set-Location $root

function Step([string]$m) { Write-Host "[dev-run] $m" -ForegroundColor Cyan }
function Warn([string]$m) { Write-Host "[dev-run] $m" -ForegroundColor Yellow }
function Fail([string]$m) { Write-Host "[dev-run] $m" -ForegroundColor Red }

# ---- preflight -----------------------------------------------------------------------------

if (-not (Test-Path (Join-Path $root "gradlew.bat"))) {
    Fail "gradlew.bat not found. Put this script in the project root."
    exit 1
}

if ($Debug) {
    $inUse = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
    if ($inUse) {
        $owner = ($inUse | Select-Object -First 1).OwningProcess
        Fail "Port $Port is already in use by PID $owner."
        Warn "Probably a previous debug client still running. Try -Clean, or pick -Port."
        exit 1
    }
}

# ---- cleanup -------------------------------------------------------------------------------

if ($Clean) {
    Step "Cleaning leftover processes and logs..."

    # Only touch Minecraft/Gradle JVMs, never the user's other java programs.
    $victims = Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" -ErrorAction SilentlyContinue |
        Where-Object {
            $_.CommandLine -and (
                $_.CommandLine -match 'devlaunch' -or
                $_.CommandLine -match 'net\.neoforged\.devlaunch' -or
                $_.CommandLine -match 'gradle-daemon' -or
                $_.CommandLine -match 'net\.neoforged\.modlauncher'
            )
        }

    if ($victims) {
        foreach ($v in $victims) {
            Step ("  stopping PID " + $v.ProcessId)
            Stop-Process -Id $v.ProcessId -Force -ErrorAction SilentlyContinue
        }
        Start-Sleep -Seconds 3
    } else {
        Step "  nothing to stop"
    }

    # A locked log file makes startup fail, so clear them first.
    Remove-Item (Join-Path $root "run\logs\*.log") -Force -ErrorAction SilentlyContinue
    Step "  logs cleared"
}

# ---- launch --------------------------------------------------------------------------------

$task = if ($Server) { 'runServer' } else { 'runClient' }
$gradleArgs = @($task, '--console=plain')

if ($Debug) {
    $suspend = if ($NoSuspend) { 'n' } else { 'y' }
    # build.gradle reads these and turns them into -agentlib:jdwp=... on the
    # forked game JVM. Gradle's own --debug-jvm does not reach a forked run task.
    $env:VOIDCORE_DEBUG_PORT = "$Port"
    $env:VOIDCORE_DEBUG_SUSPEND = $suspend
    Step "Debug mode: port $Port, suspend=$suspend"
    Step "In IDEA use Run > Attach to Process, or Remote JVM Debug on localhost:$Port"
} else {
    Remove-Item Env:\VOIDCORE_DEBUG_PORT -ErrorAction SilentlyContinue
    Remove-Item Env:\VOIDCORE_DEBUG_SUSPEND -ErrorAction SilentlyContinue
}

Step "Starting $task ..."
Step "First run downloads dependencies (minutes). Later runs take ~30s."
Write-Host ""

& (Join-Path $root "gradlew.bat") @gradleArgs

$code = $LASTEXITCODE
Write-Host ""
if ($code -eq 0) {
    Step "exited normally"
} else {
    Warn "exited with code $code"
    Warn "Usual causes: port in use, locked log file, compile error."
    Warn "Try -Clean, or run 'gradlew build' first to check compilation."
}
exit $code
