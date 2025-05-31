#Requires -Version 5.1

<#
.SYNOPSIS
    Automatically starts the appropriate Food Delivery System component based on machine IP address.

.DESCRIPTION
    This script reads a configuration file to determine which component (master, worker, or reducer)
    should run on the current machine based on its IP address. It then starts the appropriate
    Java service with the correct parameters.

.PARAMETER ConfigFile
    Path to the JSON configuration file. Defaults to "deploy-config.json"

.PARAMETER LogLevel
    Override the logging level (DEBUG, INFO, WARN, ERROR). Optional.

.PARAMETER DryRun
    Show what would be executed without actually starting the service.

.PARAMETER Force
    Force start even if another instance might be running on the same port.

.PARAMETER Components
    Specific component names to start (e.g., "master", "worker1"). If not specified, starts all components for this IP.

.EXAMPLE
    .\Start-FoodDeliveryService.ps1
    
.EXAMPLE
    .\Start-FoodDeliveryService.ps1 -ConfigFile "production-config.json" -LogLevel DEBUG

.EXAMPLE
    .\Start-FoodDeliveryService.ps1 -DryRun

.EXAMPLE
    .\Start-FoodDeliveryService.ps1 -Components "worker1", "worker2"
#>

param(
    [Parameter(Mandatory=$false)]
    [string]$ConfigFile = "deploy-config.json",
    
    [Parameter(Mandatory=$false)]
    [ValidateSet("DEBUG", "INFO", "WARN", "ERROR")]
    [string]$LogLevel,
    
    [Parameter(Mandatory=$false)]
    [switch]$DryRun,
    
    [Parameter(Mandatory=$false)]
    [switch]$Force,
    
    [Parameter(Mandatory=$false)]
    [string[]]$Components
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
                    Write-Debug "Found IP address: $($ip.IPAddress) on adapter: $($adapter.Name)"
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

# Function to check if a port is in use
function Test-PortInUse {
    param([int]$Port)
    
    try {
        $listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Any, $Port)
        $listener.Start()
        $listener.Stop()
        return $false
    }
    catch {
        return $true
    }
}

# Function to load and validate configuration
function Get-DeploymentConfig {
    param([string]$ConfigPath)
    
    if (-not (Test-Path $ConfigPath)) {
        Write-Error "Configuration file not found: $ConfigPath"
        throw "Configuration file not found"
    }
    
    try {
        $configContent = Get-Content $ConfigPath -Raw | ConvertFrom-Json
        Write-Success "Configuration loaded from: $ConfigPath"
        return $configContent
    }
    catch {
        Write-Error "Failed to parse configuration file: $($_.Exception.Message)"
        throw
    }
}

# Function to find all component configurations for the current IP
function Find-ComponentsForIP {
    param(
        [object]$Config,
        [string]$IPAddress
    )
    
    Write-Info "Looking for component configurations for IP: $IPAddress"
    
    $matchingComponents = @()
    foreach ($componentName in $Config.deployment.PSObject.Properties.Name) {
        $component = $Config.deployment.$componentName
        if ($component.ip -eq $IPAddress) {
            Write-Success "Found matching component: $componentName"
            $matchingComponents += @{
                Name = $componentName
                Config = $component
            }
        }
    }
    
    if ($matchingComponents.Count -eq 0) {
        return $null
    }
    
    Write-Info "Found $($matchingComponents.Count) component(s) for this IP address"
    return $matchingComponents
}

# Function to validate Java environment
function Test-JavaEnvironment {
    param([object]$Config)
    
    Write-Info "Validating Java environment..."
    
    # Check if Java is available
    try {
        $javaVersion = & java -version 2>&1
        if ($LASTEXITCODE -ne 0) {
            throw "Java command failed"
        }
        Write-Success "Java is available"
        Write-Debug "Java version: $($javaVersion[0])"
    }
    catch {
        Write-Error "Java is not available or not in PATH. Please install Java 11 or later."
        throw
    }
    
    # Check if classpath files exist
    $classpathParts = $Config.java.classpath -split ";"
    foreach ($part in $classpathParts) {
        if ($part -like "*/*") {
            # This is a directory or wildcard pattern
            $basePath = $part -replace "/\*$", ""
            if (-not (Test-Path $basePath)) {
                Write-Warning "Classpath directory not found: $basePath"
            }
        }
        elseif (-not (Test-Path $part)) {
            Write-Warning "Classpath file not found: $part"
        }
    }
    
    # Check if config file exists
    if ($Config.java.config_file -and -not (Test-Path $Config.java.config_file)) {
        Write-Warning "Java config file not found: $($Config.java.config_file)"
    }
}

# Function to create log directory
function Initialize-LogDirectory {
    param([object]$Config)
    
    if ($Config.logging -and $Config.logging.directory) {
        $logDir = $Config.logging.directory
        if (-not (Test-Path $logDir)) {
            Write-Info "Creating log directory: $logDir"
            New-Item -ItemType Directory -Path $logDir -Force | Out-Null
        }
    }
}

# Function to build the Java command
function Build-JavaCommand {
    param(
        [object]$Config,
        [object]$ComponentConfig,
        [string]$ComponentName
    )
    
    $javaArgs = @()
    
    # Add heap size
    if ($Config.java.heap_size) {
        $javaArgs += "-Xmx$($Config.java.heap_size)"
    }
    
    # Add classpath
    if ($Config.java.classpath) {
        $javaArgs += "-cp"
        $javaArgs += $Config.java.classpath
    }
    
    # Add system properties for logging
    if ($LogLevel) {
        $javaArgs += "-Dlogging.level=$LogLevel"
    }
    elseif ($Config.logging -and $Config.logging.level) {
        $javaArgs += "-Dlogging.level=$($Config.logging.level)"
    }
    
    # Add log file property
    if ($Config.logging -and $Config.logging.directory) {
        $logFile = Join-Path $Config.logging.directory "$ComponentName.log"
        $javaArgs += "-Dlogging.file=$logFile"
        # $logFileJava = $logFile.Replace('\', '/')
        # $javaArgs += "-Dlogging.file=$logFileJava"
    }
    
    # Add main class
    $javaArgs += $ComponentConfig.class
    
    # Add component arguments
    if ($ComponentConfig.args -and $ComponentConfig.args.Count -gt 0) {
        $javaArgs += $ComponentConfig.args
    }
    
    return $javaArgs
}

# Function to start the service
function Start-FoodDeliveryComponent {
    param(
        [object]$Config,
        [object]$ComponentMatch
    )
    
    $componentName = $ComponentMatch.Name
    $componentConfig = $ComponentMatch.Config
    
    Write-Info "Starting $componentName ($($componentConfig.component)) on port $($componentConfig.port)..."
    
    # Check if port is already in use
    if (-not $Force -and (Test-PortInUse $componentConfig.port)) {
        Write-Error "Port $($componentConfig.port) is already in use. Use -Force to override or stop the existing service."
        throw "Port conflict"
    }
    
    # Build Java command
    $javaArgs = Build-JavaCommand -Config $Config -ComponentConfig $componentConfig -ComponentName $componentName
    
    Write-Info "Java command: java $($javaArgs -join ' ')"
    
    if ($DryRun) {
        Write-Warning "DRY RUN: Would execute the above command"
        return
    }
    
    # Start the process
    try {
        Write-Info "Starting Java process..."
        $process = Start-Process -FilePath "java" -ArgumentList $javaArgs -NoNewWindow -PassThru
        
        # Wait a moment to see if the process starts successfully
        Start-Sleep -Seconds 2
        
        if ($process.HasExited) {
            Write-Error "Process exited immediately with code: $($process.ExitCode)"
            throw "Process failed to start"
        }
        
        Write-Success "Successfully started $componentName (PID: $($process.Id))"
        Write-Info "Component: $($componentConfig.component)"
        Write-Info "Port: $($componentConfig.port)"
        Write-Info "Process ID: $($process.Id)"
        
        # Save process info for later management
        $processInfo = @{
            PID = $process.Id
            Component = $componentName
            Port = $componentConfig.port
            StartTime = Get-Date
        }
        
        $processInfoFile = ".$componentName.pid"
        $processInfo | ConvertTo-Json | Set-Content $processInfoFile
        Write-Debug "Process info saved to: $processInfoFile"
        
        return $process
    }
    catch {
        Write-Error "Failed to start component: $($_.Exception.Message)"
        throw
    }
}

# Main execution
function Main {
    Write-Info "=== Food Delivery System Auto-Deployment ==="
    Write-Info "Script started at: $(Get-Date)"
    
    try {
        # Load configuration
        $config = Get-DeploymentConfig -ConfigPath $ConfigFile
        
        # Get machine IP
        $machineIP = Get-MachineIPAddress
        Write-Info "Machine IP Address: $machineIP"
        
        # Find components for this IP
        $componentMatches = Find-ComponentsForIP -Config $config -IPAddress $machineIP
        
        if (-not $componentMatches) {
            Write-Error "No component configuration found for IP address: $machineIP"
            Write-Info "Available IP addresses in configuration:"
            foreach ($componentName in $config.deployment.PSObject.Properties.Name) {
                $component = $config.deployment.$componentName
                Write-Info "  $componentName : $($component.ip)"
            }
            throw "No matching component found"
        }
        
        # Validate environment
        Test-JavaEnvironment -Config $config
        
        # Initialize logging
        Initialize-LogDirectory -Config $config
        
        # Filter components if specific ones were requested
        if ($Components -and $Components.Count -gt 0) {
            Write-Info "Filtering to requested components: $($Components -join ', ')"
            $componentMatches = $componentMatches | Where-Object { $_.Name -in $Components }
            
            if ($componentMatches.Count -eq 0) {
                Write-Error "None of the requested components ($($Components -join ', ')) are configured for IP address: $machineIP"
                throw "No matching components found"
            }
        }
        
        # Start all components for this IP
        $startedProcesses = @()
        foreach ($componentMatch in $componentMatches) {
            Write-Info ""
            Write-Info "=== Starting Component: $($componentMatch.Name) ==="
            
            try {
                $process = Start-FoodDeliveryComponent -Config $config -ComponentMatch $componentMatch
                if ($process -and -not $DryRun) {
                    $startedProcesses += @{
                        Name = $componentMatch.Name
                        Process = $process
                        Port = $componentMatch.Config.port
                    }
                }
            }
            catch {
                Write-Error "Failed to start component '$($componentMatch.Name)': $($_.Exception.Message)"
                # Continue with other components
            }
        }
        
        if (-not $DryRun) {
            Write-Success ""
            Write-Success "=== Deployment completed successfully ==="
            Write-Info "Started $($startedProcesses.Count) component(s) on this machine:"
            foreach ($startedProcess in $startedProcesses) {
                Write-Info "  - $($startedProcess.Name): Port $($startedProcess.Port), PID $($startedProcess.Process.Id)"
            }
            Write-Info ""
            Write-Info "To stop all services on this machine, use: .\Stop-FoodDeliveryService.ps1"
        }
    }
    catch {
        Write-Error "Deployment failed: $($_.Exception.Message)"
        exit 1
    }
}

# Execute main function
Main 