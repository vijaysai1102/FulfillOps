#Requires -Version 7
<#
.SYNOPSIS
  Runs the services on this machine against the PostgreSQL, Kafka and Redis containers.
.EXAMPLE
  ./scripts/run-services.ps1 start
  ./scripts/run-services.ps1 stop
#>
param(
    [Parameter(Mandatory)][ValidateSet('start', 'stop', 'status')][string]$Action,
    [string[]]$Services = @('identity-service', 'catalog-service', 'inventory-service', 'order-service', 'fulfillment-service', 'api-gateway'),
    [hashtable]$Environment = @{},
    # Quick startup by default. Pass an empty value for benchmarks so the JVM can optimize fully.
    [string]$JitOption = '-XX:TieredStopAtLevel=1'
)
$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path $PSScriptRoot -Parent
$runDirectory = Join-Path $repositoryRoot 'target/run'
$ports = @{ 'api-gateway' = 8080; 'identity-service' = 8081; 'catalog-service' = 8082; 'inventory-service' = 8083; 'order-service' = 8084; 'fulfillment-service' = 8085 }
$startupTimeoutSeconds = 120
# Oracle's java.exe on PATH only launches a second process, whose ID would be unknown here.
$javaExecutable = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java' } else { 'java' }

function Read-EnvironmentFile {
    $environmentFile = Join-Path $repositoryRoot '.env'
    if (-not (Test-Path -LiteralPath $environmentFile)) { throw 'Copy .env.example to .env first.' }
    $values = @{}
    Get-Content -LiteralPath $environmentFile | Where-Object { $_ -match '^\s*[A-Z_]+=' } | ForEach-Object {
        $name, $value = $_ -split '=', 2
        $values[$name.Trim()] = $value.Trim()
    }
    $values
}

function Get-RecordedProcess([string]$service) {
    $processFile = Join-Path $runDirectory "$service.pid"
    if (-not (Test-Path -LiteralPath $processFile)) { return $null }
    # The name check protects an unrelated program that received a recycled process ID.
    Get-Process -Id (Get-Content -LiteralPath $processFile) -ErrorAction SilentlyContinue | Where-Object ProcessName -eq 'java'
}

function Test-ServiceReady([string]$service) {
    try { (Invoke-WebRequest "http://localhost:$($ports[$service])/actuator/health/readiness" -TimeoutSec 2).StatusCode -eq 200 } catch { $false }
}

function Start-Services {
    $values = Read-EnvironmentFile
    New-Item -ItemType Directory -Force $runDirectory | Out-Null
    $serviceEnvironment = @{ DB_PASSWORD = $values.SERVICE_DB_PASSWORD ?? $values.POSTGRES_PASSWORD } + $Environment
    foreach ($name in 'SEED_DEMO_DATA', 'DEMO_USER_PASSWORD', 'JWT_PRIVATE_KEY') {
        if ($values[$name] -and -not $serviceEnvironment.ContainsKey($name)) { $serviceEnvironment[$name] = $values[$name] }
    }
    foreach ($service in $Services) {
        if (Get-RecordedProcess $service) { "$service is already running"; continue }
        $jar = Join-Path $repositoryRoot "$service/target/$service.jar"
        if (-not (Test-Path -LiteralPath $jar)) { throw "Build first: ./mvnw -DskipTests package ($jar is missing)" }
        $arguments = @('-Xmx192m', '-Xss512k', '-XX:+UseSerialGC') + @($JitOption | Where-Object { $_ }) + '-jar' + "`"$jar`""
        $process = Start-Process $javaExecutable -ArgumentList $arguments -Environment $serviceEnvironment -PassThru -WindowStyle Hidden `
            -RedirectStandardOutput (Join-Path $runDirectory "$service.log") -RedirectStandardError (Join-Path $runDirectory "$service.err.log")
        Set-Content -LiteralPath (Join-Path $runDirectory "$service.pid") -Value $process.Id
    }
    $deadline = (Get-Date).AddSeconds($startupTimeoutSeconds)
    $waiting = @($Services)
    while ($waiting -and (Get-Date) -lt $deadline) {
        Start-Sleep -Milliseconds 500
        $waiting = @($waiting | Where-Object { -not (Test-ServiceReady $_) })
    }
    if ($waiting) { throw "Not ready after $startupTimeoutSeconds seconds: $($waiting -join ', '). See $runDirectory" }
    'All services are ready. API: http://localhost:8080'
}

switch ($Action) {
    'start' { Start-Services }
    'stop' {
        foreach ($service in $Services) {
            Get-RecordedProcess $service | Stop-Process -Force
            Remove-Item -LiteralPath (Join-Path $runDirectory "$service.pid") -ErrorAction SilentlyContinue
        }
        'Stopped'
    }
    'status' { $Services | ForEach-Object { [pscustomobject]@{ Service = $_; Running = [bool](Get-RecordedProcess $_); Ready = Test-ServiceReady $_ } } }
}
