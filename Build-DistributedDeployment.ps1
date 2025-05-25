#Requires -Version 5.1

<#
.SYNOPSIS
    Builds the Food Delivery System for distributed deployment on Windows machines.

.DESCRIPTION
    This script compiles the Java projects, copies dependencies, and creates a deployment
    package that can be distributed to multiple Windows machines.

.PARAMETER OutputDir
    Directory where the deployment package will be created. Defaults to "dist"

.PARAMETER SkipTests
    Skip running tests during the build process.

.PARAMETER Clean
    Clean all target directories before building.

.EXAMPLE
    .\Build-DistributedDeployment.ps1
    
.EXAMPLE
    .\Build-DistributedDeployment.ps1 -OutputDir "deployment" -SkipTests

.EXAMPLE
    .\Build-DistributedDeployment.ps1 -Clean
#>

param(
    [Parameter(Mandatory=$false)]
    [string]$OutputDir = "dist",
    
    [Parameter(Mandatory=$false)]
    [switch]$SkipTests,
    
    [Parameter(Mandatory=$false)]
    [switch]$Clean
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

# Function to check prerequisites
function Test-Prerequisites {
    Write-Info "Checking prerequisites..."
    
    # Check Maven
    try {
        $mvnVersion = & mvn --version 2>&1
        if ($LASTEXITCODE -ne 0) {
            throw "Maven command failed"
        }
        Write-Success "Maven is available"
        Write-Debug "Maven version: $($mvnVersion[0])"
    }
    catch {
        Write-Error "Maven is not available or not in PATH. Please install Maven."
        throw
    }
    
    # Check Java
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
}

# Function to clean projects
function Invoke-CleanProjects {
    Write-Info "Cleaning all projects..."
    
    $modules = @("common", "backend", "dummy-client", "manager-console")
    
    foreach ($module in $modules) {
        if (Test-Path $module) {
            Write-Info "Cleaning $module..."
            Push-Location $module
            try {
                & mvn clean | Out-Host
                if ($LASTEXITCODE -ne 0) {
                    throw "Maven clean failed for $module"
                }
                Write-Success "Cleaned $module"
            }
            finally {
                Pop-Location
            }
        }
        else {
            Write-Warning "Module directory not found: $module"
        }
    }
}

# Function to build projects
function Invoke-BuildProjects {
    Write-Info "Building all projects..."
    
    $modules = @("common", "backend", "dummy-client", "manager-console")
    
    foreach ($module in $modules) {
        if (Test-Path $module) {
            Write-Info "Building $module..."
            Push-Location $module
            try {
                $mvnArgs = @("compile")
                if (-not $SkipTests) {
                    $mvnArgs += "test"
                }
                $mvnArgs += "dependency:copy-dependencies"
                
                & mvn $mvnArgs | Out-Host
                if ($LASTEXITCODE -ne 0) {
                    throw "Maven build failed for $module"
                }
                Write-Success "Built $module"
            }
            finally {
                Pop-Location
            }
        }
        else {
            Write-Warning "Module directory not found: $module"
        }
    }
}

# Function to create deployment package
function New-DeploymentPackage {
    param([string]$OutputDirectory)
    
    Write-Info "Creating deployment package in: $OutputDirectory"
    
    # Create output directory
    if (Test-Path $OutputDirectory) {
        Write-Info "Removing existing deployment directory..."
        Remove-Item $OutputDirectory -Recurse -Force
    }
    New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
    
    # Copy backend classes and dependencies
    Write-Info "Copying backend classes and dependencies..."
    $backendDir = Join-Path $OutputDirectory "backend"
    New-Item -ItemType Directory -Path $backendDir -Force | Out-Null
    
    if (Test-Path "backend/target/classes") {
        Copy-Item "backend/target/classes" -Destination $backendDir -Recurse
        Write-Success "Copied backend classes"
    }
    else {
        Write-Error "Backend classes not found. Make sure the build completed successfully."
        throw "Missing backend classes"
    }
    
    if (Test-Path "backend/target/dependency") {
        Copy-Item "backend/target/dependency" -Destination $backendDir -Recurse
        Write-Success "Copied backend dependencies"
    }
    else {
        Write-Error "Backend dependencies not found. Make sure dependency:copy-dependencies completed successfully."
        throw "Missing backend dependencies"
    }
    
    # Copy configuration files
    Write-Info "Copying configuration files..."
    Copy-Item "deploy-config.json" -Destination $OutputDirectory
    Copy-Item "backend/config-distributed.properties" -Destination $OutputDirectory
    Write-Success "Copied configuration files"
    
    # Copy PowerShell scripts
    Write-Info "Copying PowerShell scripts..."
    Copy-Item "Start-FoodDeliveryService.ps1" -Destination $OutputDirectory
    Copy-Item "Stop-FoodDeliveryService.ps1" -Destination $OutputDirectory
    Copy-Item "Manage-FoodDeliveryServices.ps1" -Destination $OutputDirectory
    Copy-Item "Setup-WindowsFirewall.ps1" -Destination $OutputDirectory
    Write-Success "Copied PowerShell scripts"
    
    # Create logs directory
    $logsDir = Join-Path $OutputDirectory "logs"
    New-Item -ItemType Directory -Path $logsDir -Force | Out-Null
    Write-Success "Created logs directory"
    
    # Copy other useful files
    if (Test-Path "README.md") {
        Copy-Item "README.md" -Destination $OutputDirectory
    }
    
    # Create deployment README
    $deploymentReadme = @"
# Food Delivery System - Distributed Deployment Package

This package contains everything needed to deploy the Food Delivery System across multiple Windows machines.

## Contents

- **backend/**: Compiled Java classes and dependencies
- **deploy-config.json**: IP address to component mapping configuration
- **config-distributed.properties**: Java application configuration
- **Start-FoodDeliveryService.ps1**: Auto-deployment script (starts all components for this IP)
- **Stop-FoodDeliveryService.ps1**: Service stop script
- **Manage-FoodDeliveryServices.ps1**: Comprehensive management script (start/stop/restart/status)
- **Setup-WindowsFirewall.ps1**: Windows Firewall configuration script
- **logs/**: Directory for log files

## Quick Start

1. **Configure IP Addresses**: Edit `deploy-config.json` to match your Windows machines' IP addresses
2. **Update Java Config**: Edit `config-distributed.properties` to match the same IP addresses
3. **Copy Package**: Copy this entire directory to each Windows machine
4. **Run on Each Machine**: Execute `.\Start-FoodDeliveryService.ps1` on each machine

## Configuration

### deploy-config.json
Maps IP addresses to components. Update the IP addresses to match your actual Windows machines:

```json
{
  "deployment": {
    "master": { "ip": "192.168.1.100", ... },
    "worker1": { "ip": "192.168.1.101", ... },
    ...
  }
}
```

### config-distributed.properties
Java application configuration. Make sure the IP addresses match those in deploy-config.json.

## Usage

### Quick Start (Automatic)
```powershell
# Start all components configured for this machine's IP:
.\Start-FoodDeliveryService.ps1

# Stop all components on this machine:
.\Stop-FoodDeliveryService.ps1
```

### Advanced Management
```powershell
# Use the comprehensive management script:

# Start all components for this machine
.\Manage-FoodDeliveryServices.ps1 -Action Start

# Start specific components only
.\Manage-FoodDeliveryServices.ps1 -Action Start -Components "worker1", "worker2"

# Check status of all components
.\Manage-FoodDeliveryServices.ps1 -Action Status

# Stop specific components
.\Manage-FoodDeliveryServices.ps1 -Action Stop -Components "worker1"

# Restart all components
.\Manage-FoodDeliveryServices.ps1 -Action Restart

# List all available components
.\Manage-FoodDeliveryServices.ps1 -Action List
```

### Individual Scripts
```powershell
# Start services (supports multiple components per machine)
.\Start-FoodDeliveryService.ps1
.\Start-FoodDeliveryService.ps1 -Components "worker1", "worker2"
.\Start-FoodDeliveryService.ps1 -DryRun
.\Start-FoodDeliveryService.ps1 -LogLevel DEBUG

# Stop services
.\Stop-FoodDeliveryService.ps1
.\Stop-FoodDeliveryService.ps1 -Component "worker1"
.\Stop-FoodDeliveryService.ps1 -Force

# Setup firewall (run as Administrator)
.\Setup-WindowsFirewall.ps1
.\Setup-WindowsFirewall.ps1 -Remove
```

## Prerequisites

Each Windows machine needs:
- Java 11 or later installed and in PATH
- PowerShell 5.1 or later
- Network connectivity between all machines
- Firewall configured to allow traffic on the configured ports

## Ports Used

- Master: 8080
- Workers: 8090, 8091, 8092
- Reducers: 8095, 8096

Make sure these ports are open in Windows Firewall on each machine.

## Troubleshooting

1. **IP Detection Issues**: The script automatically detects the machine's IP. If it detects the wrong IP, you may need to manually specify it in the configuration.

2. **Port Conflicts**: If ports are already in use, use the `-Force` parameter or stop conflicting services.

3. **Java Classpath Issues**: Make sure the backend directory structure is preserved when copying to each machine.

4. **Network Connectivity**: Test connectivity between machines using `telnet <ip> <port>` or similar tools.

## Build Information

Built on: $(Get-Date)
Build machine: $env:COMPUTERNAME
Build user: $env:USERNAME
"@
    
    Set-Content -Path (Join-Path $OutputDirectory "DEPLOYMENT-README.md") -Value $deploymentReadme
    Write-Success "Created deployment README"
}

# Function to create ZIP package
function New-ZipPackage {
    param([string]$OutputDirectory)
    
    $zipFile = "$OutputDirectory.zip"
    
    Write-Info "Creating ZIP package: $zipFile"
    
    try {
        if (Test-Path $zipFile) {
            Remove-Item $zipFile -Force
        }
        
        # Use .NET compression
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        [System.IO.Compression.ZipFile]::CreateFromDirectory($OutputDirectory, $zipFile)
        
        $zipSize = (Get-Item $zipFile).Length / 1MB
        Write-Success "Created ZIP package: $zipFile ($([math]::Round($zipSize, 2)) MB)"
    }
    catch {
        Write-Warning "Failed to create ZIP package: $($_.Exception.Message)"
    }
}

# Main execution
function Main {
    Write-Info "=== Food Delivery System Distributed Build ==="
    Write-Info "Build started at: $(Get-Date)"
    
    try {
        # Check prerequisites
        Test-Prerequisites
        
        # Clean if requested
        if ($Clean) {
            Invoke-CleanProjects
        }
        
        # Build projects
        Invoke-BuildProjects
        
        # Create deployment package
        New-DeploymentPackage -OutputDirectory $OutputDir
        
        # Create ZIP package
        New-ZipPackage -OutputDirectory $OutputDir
        
        Write-Success "=== Build completed successfully ==="
        Write-Info "Deployment package created in: $OutputDir"
        Write-Info "ZIP package: $OutputDir.zip"
        Write-Info ""
        Write-Info "Next steps:"
        Write-Info "1. Edit $OutputDir/deploy-config.json with your Windows machines' IP addresses"
        Write-Info "2. Edit $OutputDir/config-distributed.properties with the same IP addresses"
        Write-Info "3. Copy the $OutputDir directory to each Windows machine"
        Write-Info "4. Run Start-FoodDeliveryService.ps1 on each machine"
    }
    catch {
        Write-Error "Build failed: $($_.Exception.Message)"
        exit 1
    }
}

# Execute main function
Main 