#Requires -Version 5.1

<#
.SYNOPSIS
    Stops Food Delivery System components running on this machine.

.DESCRIPTION
    This script can stop Food Delivery System components by reading saved process information
    or by finding processes running on the configured ports.

.PARAMETER ConfigFile
    Path to the JSON configuration file. Defaults to "deploy-config.json"

.PARAMETER Component
    Specific component name to stop (e.g., "master", "worker1"). If not specified, stops all found components.

.PARAMETER Force
    Force kill processes if graceful shutdown fails.

.EXAMPLE
    .\Stop-FoodDeliveryService.ps1
    
.EXAMPLE
    .\Stop-FoodDeliveryService.ps1 -Component "worker1"

.EXAMPLE
    .\Stop-FoodDeliveryService.ps1 -Force
#>

param(
    [Parameter(Mandatory=$false)]
    [string]$ConfigFile = "deploy-config.json",
    
    [Parameter(Mandatory=$false)]
    [string]$Component,
    
    [Parameter(Mandatory=$false)]
    [switch]$Force
)

# Script configuration
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

# Color output functions
function Write-ColorOutput {
    param(
        [Parameter(Mandatory=$true)]
        [string]$Message,
        
        [Parameter(Mandatory=$false)]
        [ValidateSet("Red", "Green", "Yellow", "Blue", "Magenta", "Cyan", "White")]
        [string]$Color = "White"
    )
    
    Write-Host $Message -ForegroundColor $Color
}

function Write-Success { param([string]$Message) Write-ColorOutput $Message "Green" }
function Write-Warning { param([string]$Message) Write-ColorOutput $Message "Yellow" }
function Write-Error { param([string]$Message) Write-ColorOutput $Message "Red" }
function Write-Info { param([string]$Message) Write-ColorOutput $Message "Cyan" }

# Function to load configuration
function Get-DeploymentConfig {
    param([string]$ConfigPath)
    
    if (-not (Test-Path $ConfigPath)) {
        Write-Warning "Configuration file not found: $ConfigPath"
        return $null
    }
    
    try {
        $configContent = Get-Content $ConfigPath -Raw | ConvertFrom-Json
        return $configContent
    }
    catch {
        Write-Warning "Failed to parse configuration file: $($_.Exception.Message)"
        return $null
    }
}

# Function to get processes by port
function Get-ProcessByPort {
    param([int]$Port)
    
    try {
        $netstat = netstat -ano | Select-String ":$Port "
        if ($netstat) {
            foreach ($line in $netstat) {
                if ($line -match "\s+(\d+)$") {
                    $pid = $matches[1]
                    $process = Get-Process -Id $pid -ErrorAction SilentlyContinue
                    if ($process) {
                        return $process
                    }
                }
            }
        }
    }
    catch {
        Write-Warning "Failed to find process on port $Port : $($_.Exception.Message)"
    }
    
    return $null
}

# Function to stop a process gracefully
function Stop-ProcessGracefully {
    param(
        [System.Diagnostics.Process]$Process,
        [string]$ComponentName,
        [int]$TimeoutSeconds = 10
    )
    
    Write-Info "Stopping $ComponentName (PID: $($Process.Id))..."
    
    try {
        # Try graceful shutdown first
        if (-not $Process.HasExited) {
            $Process.CloseMainWindow()
            
            # Wait for graceful shutdown
            $waited = 0
            while (-not $Process.HasExited -and $waited -lt $TimeoutSeconds) {
                Start-Sleep -Seconds 1
                $waited++
                Write-Host "." -NoNewline
            }
            Write-Host ""
        }
        
        # Force kill if still running
        if (-not $Process.HasExited) {
            if ($Force) {
                Write-Warning "Force killing $ComponentName (PID: $($Process.Id))"
                $Process.Kill()
                $Process.WaitForExit(5000)
            }
            else {
                Write-Warning "$ComponentName did not shut down gracefully. Use -Force to kill it."
                return $false
            }
        }
        
        Write-Success "$ComponentName stopped successfully"
        return $true
    }
    catch {
        Write-Error "Failed to stop $ComponentName : $($_.Exception.Message)"
        return $false
    }
}

# Function to clean up process info file
function Remove-ProcessInfoFile {
    param([string]$ComponentName)
    
    $processInfoFile = ".$ComponentName.pid"
    if (Test-Path $processInfoFile) {
        try {
            Remove-Item $processInfoFile -Force
            Write-Info "Cleaned up process info file: $processInfoFile"
        }
        catch {
            Write-Warning "Failed to remove process info file: $processInfoFile"
        }
    }
}

# Function to stop component by saved process info
function Stop-ComponentByProcessInfo {
    param([string]$ComponentName)
    
    $processInfoFile = ".$ComponentName.pid"
    if (-not (Test-Path $processInfoFile)) {
        return $false
    }
    
    try {
        $processInfo = Get-Content $processInfoFile -Raw | ConvertFrom-Json
        $process = Get-Process -Id $processInfo.PID -ErrorAction SilentlyContinue
        
        if ($process) {
            $result = Stop-ProcessGracefully -Process $process -ComponentName $ComponentName
            if ($result) {
                Remove-ProcessInfoFile -ComponentName $ComponentName
            }
            return $result
        }
        else {
            Write-Warning "Process $($processInfo.PID) for $ComponentName is no longer running"
            Remove-ProcessInfoFile -ComponentName $ComponentName
            return $true
        }
    }
    catch {
        Write-Warning "Failed to read process info for $ComponentName : $($_.Exception.Message)"
        return $false
    }
}

# Function to stop component by port
function Stop-ComponentByPort {
    param(
        [string]$ComponentName,
        [int]$Port
    )
    
    $process = Get-ProcessByPort -Port $Port
    if ($process) {
        $result = Stop-ProcessGracefully -Process $process -ComponentName $ComponentName
        if ($result) {
            Remove-ProcessInfoFile -ComponentName $ComponentName
        }
        return $result
    }
    else {
        Write-Info "No process found running on port $Port for $ComponentName"
        Remove-ProcessInfoFile -ComponentName $ComponentName
        return $true
    }
}

# Main execution
function Main {
    Write-Info "=== Food Delivery System Service Stopper ==="
    Write-Info "Script started at: $(Get-Date)"
    
    $config = Get-DeploymentConfig -ConfigPath $ConfigFile
    $stoppedComponents = @()
    $failedComponents = @()
    
    if ($Component) {
        # Stop specific component
        Write-Info "Stopping specific component: $Component"
        
        # Try to stop by saved process info first
        $success = Stop-ComponentByProcessInfo -ComponentName $Component
        
        if (-not $success -and $config) {
            # Try to stop by port if config is available
            $componentConfig = $config.deployment.$Component
            if ($componentConfig) {
                $success = Stop-ComponentByPort -ComponentName $Component -Port $componentConfig.port
            }
        }
        
        if ($success) {
            $stoppedComponents += $Component
        }
        else {
            $failedComponents += $Component
        }
    }
    else {
        # Stop all components
        Write-Info "Stopping all Food Delivery System components..."
        
        # First, try to stop by saved process info files
        $pidFiles = Get-ChildItem -Path "." -Name ".*.pid"
        foreach ($pidFile in $pidFiles) {
            if ($pidFile.Name -match "^\.(.+)\.pid$") {
                $componentName = $matches[1]
                Write-Info "Found process info for: $componentName"
                
                $success = Stop-ComponentByProcessInfo -ComponentName $componentName
                if ($success) {
                    $stoppedComponents += $componentName
                }
                else {
                    $failedComponents += $componentName
                }
            }
        }
        
        # Then, try to stop by ports from config
        if ($config) {
            foreach ($componentName in $config.deployment.PSObject.Properties.Name) {
                if ($componentName -notin $stoppedComponents -and $componentName -notin $failedComponents) {
                    $componentConfig = $config.deployment.$componentName
                    Write-Info "Checking port $($componentConfig.port) for $componentName"
                    
                    $success = Stop-ComponentByPort -ComponentName $componentName -Port $componentConfig.port
                    if ($success) {
                        $stoppedComponents += $componentName
                    }
                    else {
                        $failedComponents += $componentName
                    }
                }
            }
        }
    }
    
    # Summary
    Write-Info "=== Stop Operation Summary ==="
    if ($stoppedComponents.Count -gt 0) {
        Write-Success "Successfully stopped components:"
        foreach ($comp in $stoppedComponents) {
            Write-Success "  - $comp"
        }
    }
    
    if ($failedComponents.Count -gt 0) {
        Write-Warning "Failed to stop components:"
        foreach ($comp in $failedComponents) {
            Write-Warning "  - $comp"
        }
        
        if (-not $Force) {
            Write-Info "Use -Force parameter to forcefully kill remaining processes"
        }
        exit 1
    }
    
    if ($stoppedComponents.Count -eq 0 -and $failedComponents.Count -eq 0) {
        Write-Info "No Food Delivery System components found running"
    }
    
    Write-Success "Stop operation completed"
}

# Execute main function
Main 