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

# Define project directories
$rootDir = $PSScriptRoot
$commonDir = Join-Path $rootDir "common"
$backendDir = Join-Path $rootDir "backend"
$managerConsoleDir = Join-Path $rootDir "manager-console"
$dummyClientDir = Join-Path $rootDir "dummy-client"
$androidClientDir = Join-Path $rootDir "android-client"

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
        $originalErrorAction = $ErrorActionPreference
        $ErrorActionPreference = "Continue"

        $javaTest = cmd /c "java -version 2>&1 && echo JAVA_SUCCESS"

        $ErrorActionPreference = $originalErrorAction

        if ($javaTest -contains "JAVA_SUCCESS") {
            Write-Success "Java is available"
            $versionLine = $javaTest | Where-Object { $_ -match "version" } | Select-Object -First 1

            if ($versionLine) {
                Write-Debug "Java version: $versionLine"
            }
        }
        else {
            throw "Java command test failed"
        }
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
    Write-Info "Building projects..."
    $modules = @($commonDir, $backendDir, $managerConsoleDir, $dummyClientDir)

    foreach ($module in $modules) {
        if (Test-Path $module) {
            Write-Info "Building $module..."
            Push-Location $module
            try {
                $mvnArgs = @("clean", "compile", "package", "install")
                if (-not $SkipTests) {
                    # Tests are included by default in package phase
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

    # Build Android client separately
    if (Test-Path $androidClientDir) {
        Write-Info "Building Android client..."
        Push-Location $androidClientDir
        try {
            # Check if gradlew.bat exists (Windows Gradle wrapper)
            if (Test-Path "gradlew.bat") {
                $gradleCmd = ".\gradlew.bat"
            } elseif (Test-Path "gradlew") {
                $gradleCmd = ".\gradlew"
            } else {
                $gradleCmd = "gradle"
            }

            # Build the Android project
            $result = cmd /c "$gradleCmd clean assembleDebug 2>&1"
            Write-Output $result
            if ($LASTEXITCODE -ne 0) {
                throw "Gradle build failed for Android client"
            }
            Write-Success "Built Android client"
        }
        finally {
            Pop-Location
        }
    } else {
        Write-Warning "Android client directory not found: $androidClientDir"
    }
}

# Function to create deployment package
function New-DeploymentPackage {
    param([string]$OutputDirectory = "dist")

    Write-Info "Creating deployment package in: $OutputDirectory"

    # Create output directory if it doesn't exist
    if (-not (Test-Path $OutputDirectory)) {
        New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
        Write-Success "Created output directory: $OutputDirectory"
    }

    # First, let's create a parent pom.xml if it doesn't exist to handle multi-module build
    Set-Location $rootDir

    if (-not (Test-Path "pom.xml")) {
        Write-Info "Creating parent pom.xml for multi-module build..."
        $parentPom = @"
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>com.fooddelivery</groupId>
    <artifactId>food-delivery-parent</artifactId>
    <version>1.0-SNAPSHOT</version>
    <packaging>pom</packaging>

    <modules>
        <module>common</module>
        <module>backend</module>
        <module>manager-console</module>
        <module>dummy-client</module>
    </modules>

    <properties>
        <maven.compiler.source>1.8</maven.compiler.source>
        <maven.compiler.target>1.8</maven.compiler.target>
    </properties>
</project>
"@
        $parentPom | Out-File -FilePath "pom.xml" -Encoding UTF8
        Write-Success "Parent pom.xml created"
    }

    # Build all modules using parent pom
    Write-Info "Building all modules using multi-module approach..."
    $result = cmd /c "mvn clean install 2>&1"
    Write-Output $result

    if ($LASTEXITCODE -ne 0) {
        Write-Error "Maven multi-module build failed"
        Write-Error "Build output: $result"
        throw "Maven multi-module build failed"
    }

    Write-Success "All Maven modules built successfully"

    # Copy built JARs and dependencies to output directory
    Write-Info "Copying built artifacts to deployment directory..."
    
    $modules = @("common", "backend", "manager-console", "dummy-client")
    foreach ($module in $modules) {
        $moduleTargetDir = Join-Path $module "target"
        if (Test-Path $moduleTargetDir) {
            $moduleOutputDir = Join-Path $OutputDirectory $module
            if (-not (Test-Path $moduleOutputDir)) {
                New-Item -ItemType Directory -Path $moduleOutputDir -Force | Out-Null
            }
            
            # Copy JAR files
            $jarFiles = Get-ChildItem $moduleTargetDir -Filter "*.jar"
            foreach ($jar in $jarFiles) {
                Copy-Item $jar.FullName -Destination $moduleOutputDir
                Write-Success "Copied $($jar.Name) to $moduleOutputDir"
            }
            
            # Copy dependencies if they exist
            $dependencyDir = Join-Path $moduleTargetDir "dependency"
            if (Test-Path $dependencyDir) {
                $moduleDepsDir = Join-Path $moduleOutputDir "dependencies"
                Copy-Item $dependencyDir -Destination $moduleDepsDir -Recurse -Force
                Write-Success "Copied dependencies for $module"
            }
        }
    }

    # Build android-client
    if (Test-Path $androidClientDir) {
        Write-Info "Checking Android SDK configuration..."

        # Check if Android SDK is configured
        $androidSdkConfigured = $false
        if ($env:ANDROID_HOME -and (Test-Path $env:ANDROID_HOME)) {
            $androidSdkConfigured = $true
        } elseif (Test-Path (Join-Path $androidClientDir "local.properties")) {
            $localProps = Get-Content (Join-Path $androidClientDir "local.properties") | Where-Object { $_ -match "sdk.dir=" }
            if ($localProps) {
                $sdkPath = ($localProps -split "=")[1].Trim()
                if (Test-Path $sdkPath.Replace("\\", "\")) {
                    $androidSdkConfigured = $true
                }
            }
        }

        if ($androidSdkConfigured) {
            Write-Info "Building Android client..."
            Set-Location $androidClientDir

            # Check if gradlew.bat exists (Windows Gradle wrapper)
            if (Test-Path "gradlew.bat") {
                $gradleCmd = ".\gradlew.bat"
            } elseif (Test-Path "gradlew") {
                $gradleCmd = ".\gradlew"
            } else {
                $gradleCmd = "gradle"
            }

            # Build the Android project
            $result = cmd /c "$gradleCmd clean assembleDebug 2>&1"
            Write-Output $result
            if ($LASTEXITCODE -ne 0) {
                Write-Error "Gradle build failed for Android client"
                throw "Gradle build failed for Android client"
            }
            Write-Success "Android client build completed"

            # Copy APK to output directory
            $apkPath = Join-Path $androidClientDir "app\build\outputs\apk\debug\app-debug.apk"
            if (Test-Path $apkPath) {
                Copy-Item $apkPath -Destination (Join-Path $OutputDirectory "food-delivery-android.apk")
                Write-Success "Copied Android APK to deployment directory"
            }

            Set-Location $rootDir
        } else {
            Write-Warning "Android SDK not configured. Skipping Android build. Install Android Studio or configure ANDROID_HOME."
            Set-Location $rootDir
        }
    } else {
        Write-Info "No Android client directory found"
    }

    Write-Success "Deployment package creation completed"
}

# Function to create ZIP package
function New-ZipPackage {
    param([string]$OutputDirectory)

    # Ensure we're in the root directory and use full paths
    Set-Location $rootDir
    $fullOutputPath = Join-Path $rootDir $OutputDirectory
    $zipFile = Join-Path $rootDir "$OutputDirectory.zip"

    Write-Info "Creating ZIP package: $zipFile"

    try {
        if (Test-Path $zipFile) {
            Remove-Item $zipFile -Force
            Write-Info "Removed existing ZIP file: $zipFile"
        }

        # Verify the source directory exists
        if (-not (Test-Path $fullOutputPath)) {
            throw "Output directory not found: $fullOutputPath"
        }

        # Use .NET compression
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        [System.IO.Compression.ZipFile]::CreateFromDirectory($fullOutputPath, $zipFile)
        
        $zipSize = (Get-Item $zipFile).Length / 1MB
        Write-Success "Created ZIP package: $zipFile ($([math]::Round($zipSize, 2)) MB)"
    }
    catch {
        Write-Error "Failed to create ZIP package: $($_.Exception.Message)"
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

        if ($OutputDir -and $OutputDir.Trim() -ne "") {
            Write-Info "Next steps:"
            Write-Info "1. Edit $OutputDir/deploy-config.json with your Windows machines' IP addresses"
            Write-Info "2. Edit $OutputDir/config-distributed.properties with the same IP addresses"
            Write-Info "3. Copy the $OutputDir directory to each Windows machine"
            Write-Info "4. Run Start-FoodDeliveryService.ps1 on each machine"
        }
    }
    catch {
        Write-Error "Build failed: $($_.Exception.Message)"
        exit 1
    }
}

# Execute main function
Main
