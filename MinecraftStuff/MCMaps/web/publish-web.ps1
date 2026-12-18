param(
    [string[]]$Runtimes = @("win-x64", "linux-x64"),
    [string]$Configuration = "Release",
    [string]$OutputRoot = "$PSScriptRoot\dist"
)

$ErrorActionPreference = "Stop"
$project = Join-Path $PSScriptRoot "MCMaps.Web\MCMaps.Web.csproj"

$dotnet = "dotnet"
if (Test-Path "$env:USERPROFILE\.dotnet\dotnet.exe") {
    $userSdks = & "$env:USERPROFILE\.dotnet\dotnet.exe" --list-sdks 2>$null
    if ($userSdks -match "^10\.") {
        $dotnet = "$env:USERPROFILE\.dotnet\dotnet.exe"
    }
}

New-Item -ItemType Directory -Force -Path $OutputRoot | Out-Null

foreach ($rid in $Runtimes) {
    $stageDir = Join-Path $OutputRoot "stage-$rid"
    if (Test-Path $stageDir) { Remove-Item -Recurse -Force $stageDir }

    Write-Host "Publishing MC Maps Web ($rid)..." -ForegroundColor Cyan
    & $dotnet publish $project `
        -c $Configuration `
        -r $rid `
        --self-contained true `
        -p:PublishSingleFile=true `
        -p:IncludeNativeLibrariesForSelfExtract=true `
        -p:EnableCompressionInSingleFile=true `
        -p:DebugType=none `
        -p:DebugSymbols=false `
        -o $stageDir

    if ($LASTEXITCODE -ne 0) {
        throw "dotnet publish failed for $rid"
    }

    $ext = if ($rid.StartsWith("win-")) { ".exe" } else { "" }
    $srcBin = Join-Path $stageDir "mcmaps-web$ext"
    $destBin = Join-Path $OutputRoot "mcmaps-web-$rid$ext"

    Copy-Item -Force $srcBin $destBin
    Remove-Item -Recurse -Force $stageDir

    $sizeMb = [Math]::Round((Get-Item $destBin).Length / 1MB, 1)
    Write-Host "Created $destBin ($sizeMb MB)" -ForegroundColor Green
}
