#Requires -Version 5.1

<#
.SYNOPSIS
    Comprehensive management script for Food Delivery System components on a single machine.

.DESCRIPTION
    This script provides a unified interface to start, stop, restart, and monitor multiple
    Food Delivery System components running on the same Windows machine.

.PARAMETER Action
    The action to perform: Start, Stop, Restart, Status, or List

.PARAMETER Components
    Specific component names to manage. If not specified, manages all components for this IP.

.PARAMETER ConfigFile
    Path to the JSON configuration file. Defaults to "deploy-config.json"

.PARAMETER LogLevel
    Override the logging level for start operations (DEBUG, INFO, WARN, ERROR).

.PARAMETER Force
    Force operations (force start if ports in use, force kill if graceful shutdown fails).

.PARAMETER DryRun
    Show what would be executed without actually performing the action.

.EXAMPLE
    .\Manage-FoodDeliveryServices.ps1 -Action Start
    
.EXAMPLE
    .\Manage-FoodDeliveryServices.ps1 -Action Stop -Components "worker1", "worker2"

.EXAMPLE
    .\Manage-FoodDeliveryServices.ps1 -Action Status

.EXAMPLE
    .\Manage-FoodDeliveryServices.ps1 -Action Restart -Force

.EXAMPLE
    .\Manage-FoodDeliveryServices.ps1 -Action List
#>

param(
    [Parameter(Mandatory=$true)]
    [ValidateSet("Start", "Stop", "Restart", "Status", "List")]
    [string]$Action,
    
    [Parameter(Mandatory=$false)]
    [string[]]$Components,
    
    [Parameter(Mandatory=$false)]
    [string]$ConfigFile = "deploy-config.json",
    
    [Parameter(Mandatory=$false)]
    [ValidateSet("DEBUG", "INFO", "WARN", "ERROR")]
    [string]$LogLevel,
    
    [Parameter(Mandatory=$false)]
    [switch]$Force,
    
    [Parameter(Mandatory=$false)]
    [switch]$DryRun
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
function Write-Debug { param([string]$Message) Write-ColorOutput $Message "Magenta" }

# Function to get the machine's primary IP address
function Get-MachineIPAddress {
    try {
        # Get all network adapters that are up and have an IP address
        $adapters = Get-NetAdapter | Where-Object { $_.Status -eq "Up" }
        
        foreach ($adapter in $adapters) {
            $ipConfig = Get-NetIPAddress -InterfaceIndex $adapter.InterfaceIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue
            
            foreach ($ip in $ipConfig) {
                # Skip loopback and APIPA addresses
                if ($ip.IPAddress -notmatch "^127\." -and $ip.IPAddress -notmatch "^169\.254\.") {
                    return $ip.IPAddress
                }
            }
        }
        
        # Fallback: try to get IP by connecting to a remote address
        $socket = New-Object System.Net.Sockets.UdpClient
        $socket.Connect("8.8.8.8", 53)
        $localEndpoint = $socket.Client.LocalEndPoint
        $socket.Close()
        return $localEndpoint.Address.ToString()
    }
    catch {
        Write-Error "Failed to determine machine IP address: $($_.Exception.Message)"
        throw
    }
}

# Function to load configuration
function Get-DeploymentConfig {
    param([string]$ConfigPath)
    
    if (-not (Test-Path $ConfigPath)) {
        Write-Error "Configuration file not found: $ConfigPath"
        throw "Configuration file not found"
    }
    
    try {
        $configContent = Get-Content $ConfigPath -Raw | ConvertFrom-Json
        return $configContent
    }
    catch {
        Write-Error "Failed to parse configuration file: $($_.Exception.Message)"
        throw
    }
}

# Function to find all components for the current IP
function Get-ComponentsForMachine {
    param(
        [object]$Config,
        [string]$IPAddress,
        [string[]]$FilterComponents = $null
    )
    
    $allComponents = @()
    foreach ($componentName in $Config.deployment.PSObject.Properties.Name) {
        $component = $Config.deployment.$componentName
        if ($component.ip -eq $IPAddress) {
            $allComponents += @{
                Name = $componentName
                Config = $component
            }
        }
    }
    
    # Filter if specific components requested
    if ($FilterComponents -and $FilterComponents.Count -gt 0) {
        $allComponents = $allComponents | Where-Object { $_.Name -in $FilterComponents }
    }
    
    return $allComponents
}

# Function to get process info from PID file
function Get-ComponentProcessInfo {
    param([string]$ComponentName)
    
    $processInfoFile = ".$ComponentName.pid"
    if (-not (Test-Path $processInfoFile)) {
        return $null
    }
    
    try {
        $processInfo = Get-Content $processInfoFile -Raw | ConvertFrom-Json
        $process = Get-Process -Id $processInfo.PID -ErrorAction SilentlyContinue
        
        if ($process) {
            return @{
                PID = $processInfo.PID
                Process = $process
                Port = $processInfo.Port
                StartTime = $processInfo.StartTime
                IsRunning = $true
            }
        }
        else {
            return @{
                PID = $processInfo.PID
                Process = $null
                Port = $processInfo.Port
                StartTime = $processInfo.StartTime
                IsRunning = $false
            }
        }
    }
    catch {
        return $null
    }
}

# Function to get process by port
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
        # Ignore errors
    }
    
    return $null
}

# Function to show component status
function Show-ComponentStatus {
    param([object[]]$ComponentList)
    
    Write-Info "=== Component Status ==="
    
    $statusTable = @()
    foreach ($comp in $ComponentList) {
        $processInfo = Get-ComponentProcessInfo -ComponentName $comp.Name
        $portProcess = Get-ProcessByPort -Port $comp.Config.port
        
        $status = "Stopped"
        $pid = "N/A"
        $startTime = "N/A"
        
        if ($processInfo -and $processInfo.IsRunning) {
            $status = "Running"
            $pid = $processInfo.PID
            $startTime = $processInfo.StartTime
        }
        elseif ($portProcess) {
            $status = "Running (Unknown)"
            $pid = $portProcess.Id
            $startTime = $portProcess.StartTime.ToString()
        }
        
        $statusTable += [PSCustomObject]@{
            Component = $comp.Name
            Type = $comp.Config.component
            Port = $comp.Config.port
            Status = $status
            PID = $pid
            StartTime = $startTime
        }
    }
    
    $statusTable | Format-Table -AutoSize
}

# Function to start components
function Start-Components {
    param([object[]]$ComponentList)
    
    Write-Info "=== Starting Components ==="
    
    $startArgs = @()
    $startArgs += "-ConfigFile", $ConfigFile
    
    if ($LogLevel) {
        $startArgs += "-LogLevel", $LogLevel
    }
    
    if ($Force) {
        $startArgs += "-Force"
    }
    
    if ($DryRun) {
        $startArgs += "-DryRun"
    }
    
    if ($Components -and $Components.Count -gt 0) {
        $startArgs += "-Components", $Components
    }
    
    Write-Info "Executing: .\Start-FoodDeliveryService.ps1 $($startArgs -join ' ')"
    
    if (-not $DryRun) {
        & ".\Start-FoodDeliveryService.ps1" @startArgs
    }
    else {
        Write-Warning "DRY RUN: Would execute the above command"
    }
}

# Function to stop components
function Stop-Components {
    param([object[]]$ComponentList)
    
    Write-Info "=== Stopping Components ==="
    
    $stopArgs = @()
    $stopArgs += "-ConfigFile", $ConfigFile
    
    if ($Force) {
        $stopArgs += "-Force"
    }
    
    if ($Components -and $Components.Count -gt 0) {
        foreach ($comp in $Components) {
            Write-Info "Stopping component: $comp"
            $compStopArgs = $stopArgs + @("-Component", $comp)
            
            if (-not $DryRun) {
                & ".\Stop-FoodDeliveryService.ps1" @compStopArgs
            }
            else {
                Write-Warning "DRY RUN: Would execute: .\Stop-FoodDeliveryService.ps1 $($compStopArgs -join ' ')"
            }
        }
    }
    else {
        Write-Info "Stopping all components"
        if (-not $DryRun) {
            & ".\Stop-FoodDeliveryService.ps1" @stopArgs
        }
        else {
            Write-Warning "DRY RUN: Would execute: .\Stop-FoodDeliveryService.ps1 $($stopArgs -join ' ')"
        }
    }
}

# Function to restart components
function Restart-Components {
    param([object[]]$ComponentList)
    
    Write-Info "=== Restarting Components ==="
    
    # Stop first
    Stop-Components -ComponentList $ComponentList
    
    if (-not $DryRun) {
        # Wait a moment for processes to fully stop
        Write-Info "Waiting for processes to stop..."
        Start-Sleep -Seconds 3
    }
    
    # Then start
    Start-Components -ComponentList $ComponentList
}

# Function to list all available components
function Show-AvailableComponents {
    param([object]$Config)
    
    Write-Info "=== Available Components ==="
    
    $machineIP = Get-MachineIPAddress
    Write-Info "Machine IP: $machineIP"
    Write-Info ""
    
    $componentsTable = @()
    foreach ($componentName in $Config.deployment.PSObject.Properties.Name) {
        $component = $Config.deployment.$componentName
        $onThisMachine = $component.ip -eq $machineIP
        
        $componentsTable += [PSCustomObject]@{
            Component = $componentName
            Type = $component.component
            IP = $component.ip
            Port = $component.port
            "On This Machine" = if ($onThisMachine) { "Yes" } else { "No" }
        }
    }
    
    $componentsTable | Format-Table -AutoSize
    
    $localComponents = $componentsTable | Where-Object { $_."On This Machine" -eq "Yes" }
    if ($localComponents.Count -gt 0) {
        Write-Success "Components configured for this machine ($machineIP):"
        foreach ($comp in $localComponents) {
            Write-Success "  - $($comp.Component) ($($comp.Type)) on port $($comp.Port)"
        }
    }
    else {
        Write-Warning "No components are configured for this machine's IP address ($machineIP)"
    }
}

# Main execution
function Main {
    Write-Info "=== Food Delivery System Service Manager ==="
    Write-Info "Action: $Action"
    Write-Info "Started at: $(Get-Date)"
    
    try {
        # Load configuration
        $config = Get-DeploymentConfig -ConfigPath $ConfigFile
        
        if ($Action -eq "List") {
            Show-AvailableComponents -Config $config
            return
        }
        
        # Get machine IP and find components
        $machineIP = Get-MachineIPAddress
        Write-Info "Machine IP: $machineIP"
        
        $componentList = Get-ComponentsForMachine -Config $config -IPAddress $machineIP -FilterComponents $Components
        
        if ($componentList.Count -eq 0) {
            if ($Components -and $Components.Count -gt 0) {
                Write-Error "None of the requested components ($($Components -join ', ')) are configured for IP address: $machineIP"
            }
            else {
                Write-Error "No components are configured for IP address: $machineIP"
            }
            Write-Info "Use -Action List to see all available components"
            throw "No matching components found"
        }
        
        Write-Info "Managing $($componentList.Count) component(s): $($componentList.Name -join ', ')"
        Write-Info ""
        
        # Perform the requested action
        switch ($Action) {
            "Start" {
                Start-Components -ComponentList $componentList
            }
            "Stop" {
                Stop-Components -ComponentList $componentList
            }
            "Restart" {
                Restart-Components -ComponentList $componentList
            }
            "Status" {
                Show-ComponentStatus -ComponentList $componentList
            }
        }
        
        Write-Success ""
        Write-Success "=== $Action operation completed ==="
    }
    catch {
        Write-Error "Operation failed: $($_.Exception.Message)"
        exit 1
    }
}

# Execute main function
Main 