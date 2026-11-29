#Requires -Version 5.1
<#
.SYNOPSIS
    Recompile classes for hot-swap, and explain what can and cannot be swapped.

.DESCRIPTION
    Hot-swap only replaces METHOD BODIES. The JVM will refuse a redefinition that
    adds or removes a class, field, method, or that changes a signature.

    This script does two things:
      1. Runs `gradlew compileJava` (fast, incremental) so build/classes is fresh.
      2. Prints what class of change you just made, and what to do about it.

    The actual push into the running JVM is done by the debugger, not by this
    script: IDEA does it automatically on "Build Project" (Ctrl+F9) while a
    debug session is attached. Without IDEA attached, nothing is swapped --
    which is why plain gradlew runClient cannot hot-swap.

.PARAMETER Quiet
    Only compile, do not print the guidance block.

.EXAMPLE
    .\dev-reload.ps1
#>
param(
    [switch]$Quiet
)

$ErrorActionPreference = 'Continue'
$root = $PSScriptRoot
Set-Location $root

function Step([string]$m) { Write-Host "[dev-reload] $m" -ForegroundColor Cyan }
function Ok([string]$m) { Write-Host "  [ok]  $m" -ForegroundColor Green }
function Bad([string]$m) { Write-Host "  [!!]  $m" -ForegroundColor Red }

# Detect whether a debug client is actually listening; without it nothing swaps.
$debugAttached = $false
foreach ($port in 5005, 5006, 5007) {
    if (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) {
        $debugAttached = $true
        Step "A JVM is listening for debugger on port $port"
        break
    }
}
if (-not $debugAttached) {
    Bad "No debug port listening."
    Write-Host "         Hot-swap needs a debugger attached. Start with:" -ForegroundColor DarkGray
    Write-Host "           .\dev-run.ps1 -Debug" -ForegroundColor Yellow
    Write-Host "         or use IDEA's Debug (bug icon), not Run." -ForegroundColor DarkGray
    Write-Host ""
}

# Incremental compile. This is exactly what IDEA's Build Project does.
Step "Compiling..."
$output = & (Join-Path $root "gradlew.bat") compileJava --console=plain --no-daemon 2>&1 | Out-String
$ok = $output -match 'BUILD SUCCESSFUL'

if ($ok) {
    Ok "compileJava succeeded"
} else {
    Bad "compileJava FAILED - fix errors first; nothing can be swapped from broken classes"
    Write-Host ""
    ($output -split "`n" | Select-String -Pattern 'error:|错误:|FAILED' | Select-Object -First 12) |
        ForEach-Object { Write-Host ("        " + $_.Line.Trim()) -ForegroundColor DarkRed }
    exit 1
}

if ($Quiet) { exit 0 }

# Guidance block.
Write-Host ""
Write-Host "=== what just got compiled, and what happens next ===" -ForegroundColor Yellow
Write-Host ""
Write-Host "  Swappable (no restart, no F3+T):"
Write-Host "    - method bodies: UI coords, colours, draw order, if/else branches,"
Write-Host "      render/init/tick bodies, button callbacks"
Write-Host "    -> In IDEA with a Debug session attached, Ctrl+F9 already pushed them."
Write-Host "       In game: close the GUI and reopen it."
Write-Host ""
Write-Host "  Swappable but needs F3+T (not Java at all):"
Write-Host "    - textures, lang files, models, blockstates, any JSON under assets/ or data/"
Write-Host ""
Write-Host "  NOT swappable - restart the client:"
Write-Host "    - new/removed class, field, method"
Write-Host "    - changed method signature, superclass, generics"
Write-Host "    - block / item / BlockEntity / menu / payload registration"
Write-Host "    - mixins, event registrations, network packet definitions"
Write-Host "    - constructor bodies that get re-run by new()"
Write-Host "    IDEA reports 'HotSwap failed' for these; that is expected, not a bug."
Write-Host ""
Write-Host "  This project specifically:" -ForegroundColor Cyan
Write-Host "    - PowerCoreScreen.render / UpgradeTreeScreen.render : swappable"
Write-Host "    - VoidPalette constants                             : swappable (values are inlined"
Write-Host "                                                           into call sites, so other"
Write-Host "                                                           classes need recompile too)"
Write-Host "    - modifying UpgradeNode / CostEntry record shape    : restart"
Write-Host "    - adding an upgrade node JSON                       : F3+T (but tree is rebuilt"
Write-Host "                                                           from the synced snapshot)"
Write-Host ""
