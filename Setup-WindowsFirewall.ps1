#Requires -Version 5.1
#Requires -RunAsAdministrator

<#
.SYNOPSIS
    Configures Windows Firewall rules for the Food Delivery System.

.DESCRIPTION
    This script creates inbound firewall rules to allow traffic on the ports used by
    the Food Delivery System components (master, workers, reducers).

.PARAMETER Remove
    Remove the firewall rules instead of creating them.

.EXAMPLE
    .\Setup-WindowsFirewall.ps1
    
.EXAMPLE
    .\Setup-WindowsFirewall.ps1 -Remove
#>

param(
    [Parameter(Mandatory=$false)]
    [switch]$Remove
)

# Script configuration
$ErrorActionPreference = "Stop"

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

# Check if running as administrator
function Test-Administrator {
    $currentUser = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object Security.Principal.WindowsPrincipal($currentUser)
    return $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

# Function to create firewall rules
function New-FirewallRules {
    Write-Info "Creating Windows Firewall rules for Food Delivery System..."
    
    $rules = @(
        @{ Name = "Food-Delivery-Master"; Port = 8080; Description = "Food Delivery System - Master Server" },
        @{ Name = "Food-Delivery-Worker1"; Port = 8090; Description = "Food Delivery System - Worker 1" },
        @{ Name = "Food-Delivery-Worker2"; Port = 8091; Description = "Food Delivery System - Worker 2" },
        @{ Name = "Food-Delivery-Worker3"; Port = 8092; Description = "Food Delivery System - Worker 3" },
        @{ Name = "Food-Delivery-Reducer1"; Port = 8095; Description = "Food Delivery System - Reducer 1" },
        @{ Name = "Food-Delivery-Reducer2"; Port = 8096; Description = "Food Delivery System - Reducer 2" }
    )
    
    foreach ($rule in $rules) {
        try {
            # Check if rule already exists
            $existingRule = Get-NetFirewallRule -DisplayName $rule.Name -ErrorAction SilentlyContinue
            if ($existingRule) {
                Write-Warning "Firewall rule '$($rule.Name)' already exists. Skipping."
                continue
            }
            
            # Create the rule
            New-NetFirewallRule -DisplayName $rule.Name `
                               -Direction Inbound `
                               -Protocol TCP `
                               -LocalPort $rule.Port `
                               -Action Allow `
                               -Description $rule.Description | Out-Null
            
            Write-Success "Created firewall rule: $($rule.Name) (Port $($rule.Port))"
        }
        catch {
            Write-Error "Failed to create firewall rule '$($rule.Name)': $($_.Exception.Message)"
        }
    }
}

# Function to remove firewall rules
function Remove-FirewallRules {
    Write-Info "Removing Windows Firewall rules for Food Delivery System..."
    
    $ruleNames = @(
        "Food-Delivery-Master",
        "Food-Delivery-Worker1", 
        "Food-Delivery-Worker2",
        "Food-Delivery-Worker3",
        "Food-Delivery-Reducer1",
        "Food-Delivery-Reducer2"
    )
    
    foreach ($ruleName in $ruleNames) {
        try {
            $existingRule = Get-NetFirewallRule -DisplayName $ruleName -ErrorAction SilentlyContinue
            if ($existingRule) {
                Remove-NetFirewallRule -DisplayName $ruleName
                Write-Success "Removed firewall rule: $ruleName"
            }
            else {
                Write-Info "Firewall rule '$ruleName' not found. Skipping."
            }
        }
        catch {
            Write-Error "Failed to remove firewall rule '$ruleName': $($_.Exception.Message)"
        }
    }
}

# Function to show current rules
function Show-FirewallRules {
    Write-Info "Current Food Delivery System firewall rules:"
    
    $ruleNames = @(
        "Food-Delivery-Master",
        "Food-Delivery-Worker1", 
        "Food-Delivery-Worker2",
        "Food-Delivery-Worker3",
        "Food-Delivery-Reducer1",
        "Food-Delivery-Reducer2"
    )
    
    $foundRules = @()
    foreach ($ruleName in $ruleNames) {
        $rule = Get-NetFirewallRule -DisplayName $ruleName -ErrorAction SilentlyContinue
        if ($rule) {
            $portFilter = $rule | Get-NetFirewallPortFilter
            $foundRules += [PSCustomObject]@{
                Name = $rule.DisplayName
                Port = $portFilter.LocalPort
                Enabled = $rule.Enabled
                Action = $rule.Action
            }
        }
    }
    
    if ($foundRules.Count -gt 0) {
        $foundRules | Format-Table -AutoSize
    }
    else {
        Write-Warning "No Food Delivery System firewall rules found."
    }
}

# Main execution
function Main {
    Write-Info "=== Food Delivery System Firewall Setup ==="
    
    # Check administrator privileges
    if (-not (Test-Administrator)) {
        Write-Error "This script must be run as Administrator to modify Windows Firewall rules."
        Write-Info "Please right-click PowerShell and select 'Run as Administrator', then run this script again."
        exit 1
    }
    
    try {
        if ($Remove) {
            Remove-FirewallRules
            Write-Success "Firewall rules removal completed."
        }
        else {
            New-FirewallRules
            Write-Success "Firewall rules creation completed."
        }
        
        Write-Info ""
        Show-FirewallRules
        
        Write-Info ""
        Write-Info "=== Summary ==="
        if ($Remove) {
            Write-Success "Food Delivery System firewall rules have been removed."
        }
        else {
            Write-Success "Food Delivery System firewall rules have been configured."
            Write-Info "The following ports are now open for inbound traffic:"
            Write-Info "  - 8080 (Master Server)"
            Write-Info "  - 8090-8092 (Worker Servers)"
            Write-Info "  - 8095-8096 (Reducer Servers)"
        }
    }
    catch {
        Write-Error "Firewall setup failed: $($_.Exception.Message)"
        exit 1
    }
}

# Execute main function
Main 