param(
    [string]$Label = "snapshot",
    [switch]$SkipApks
)

$ErrorActionPreference = "Stop"

$ProjectRoot = Split-Path -Parent $PSScriptRoot
$GradleFile = Join-Path $ProjectRoot "app\build.gradle.kts"
$VersionName = "2.0.0"
if (Test-Path $GradleFile) {
    $m = [regex]::Match((Get-Content $GradleFile -Raw), 'versionName\s*=\s*"([^"]+)"')
    if ($m.Success) { $VersionName = $m.Groups[1].Value }
}

$SafeLabel = ($Label -replace '[^a-zA-Z0-9._-]', '-').Trim('-')
if ([string]::IsNullOrWhiteSpace($SafeLabel)) { $SafeLabel = "snapshot" }
$Timestamp = Get-Date -Format "yyyy-MM-dd_HHmmss_fff"
$ReleaseRoot = Join-Path $ProjectRoot "releases"
$TargetDir = Join-Path $ReleaseRoot "${Timestamp}_AnnaTranslator-v$VersionName-$SafeLabel"

New-Item -ItemType Directory -Path $TargetDir -Force | Out-Null

# 1. Build clean source-only ZIP (excludes caches, build/outputs, releases, local SDK paths & signing keys)
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$SrcZipPath = Join-Path $TargetDir "${Timestamp}_AnnaTranslator-v$VersionName-$SafeLabel-src.zip"
$ExcludedTopDirs = @(".gradle", ".kotlin", "releases", ".git", ".idea")
$ExcludedRelPrefixes = @("app\build\", "build\")
$ExcludedFileNames = @("local.properties", "keystore.properties")
$ExcludedExtensions = @(".jks", ".keystore", ".p12", ".pem", ".key")

if (Test-Path $SrcZipPath) { Remove-Item $SrcZipPath -Force }
$zip = [System.IO.Compression.ZipFile]::Open($SrcZipPath, [System.IO.Compression.ZipArchiveMode]::Create)
try {
    $allFiles = Get-ChildItem -Path $ProjectRoot -Recurse -File -Force
    foreach ($file in $allFiles) {
        $rel = $file.FullName.Substring($ProjectRoot.Length).TrimStart('\', '/')
        $norm = $rel.Replace('/', '\')

        $firstSeg = $norm.Split('\')[0]
        if ($ExcludedTopDirs -contains $firstSeg) { continue }
        $skipRel = $false
        foreach ($pref in $ExcludedRelPrefixes) {
            if ($norm.Equals($pref, [System.StringComparison]::OrdinalIgnoreCase) -or
                $norm.StartsWith($pref, [System.StringComparison]::OrdinalIgnoreCase)) {
                $skipRel = $true
                break
            }
        }
        if ($skipRel) { continue }
        if ($ExcludedFileNames -contains $file.Name) { continue }
        if ($ExcludedExtensions -contains $file.Extension.ToLowerInvariant()) { continue }

        $entryName = $rel.Replace('\', '/')
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $file.FullName, $entryName, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally {
    $zip.Dispose()
}

# 2. Archive built APKs (if requested and available)
$ManifestLines = @(
    "AnnaTranslator Snapshot Backup",
    "Timestamp: $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz')",
    "Version: $VersionName",
    "Label: $SafeLabel",
    "SourceArchive: $(Split-Path -Leaf $SrcZipPath) ($( (Get-Item $SrcZipPath).Length ) bytes)"
)

if (-not $SkipApks) {
    $DebugApk = Join-Path $ProjectRoot "app\build\outputs\apk\debug\app-debug.apk"
    $ReleaseApk = Join-Path $ProjectRoot "app\build\outputs\apk\release\app-release-unsigned.apk"

    if (Test-Path $DebugApk) {
        $DestDebug = Join-Path $TargetDir "${Timestamp}_AnnaTranslator-v$VersionName-$SafeLabel-debug.apk"
        Copy-Item $DebugApk $DestDebug -Force
        $hash = (Get-FileHash $DestDebug -Algorithm SHA256).Hash
        $ManifestLines += "DebugAPK: $(Split-Path -Leaf $DestDebug) ($( (Get-Item $DestDebug).Length ) bytes) SHA256=$hash"
    }
    $SignedApk = Join-Path $ProjectRoot "app\build\outputs\apk\release\app-release.apk"
    if (Test-Path $SignedApk) {
        $DestSigned = Join-Path $TargetDir "${Timestamp}_AnnaTranslator-v$VersionName-$SafeLabel-release.apk"
        Copy-Item $SignedApk $DestSigned
        $ManifestLines += "SignedAPK: $(Split-Path -Leaf $DestSigned) SHA256=$((Get-FileHash $DestSigned -Algorithm SHA256).Hash)"
    }
    if (Test-Path $ReleaseApk) {
        $DestRel = Join-Path $TargetDir "${Timestamp}_AnnaTranslator-v$VersionName-$SafeLabel-release-unsigned.apk"
        Copy-Item $ReleaseApk $DestRel -Force
        $hash = (Get-FileHash $DestRel -Algorithm SHA256).Hash
        $ManifestLines += "ReleaseAPK: $(Split-Path -Leaf $DestRel) ($( (Get-Item $DestRel).Length ) bytes) SHA256=$hash"
    }
}

$ManifestLines | Set-Content -Path (Join-Path $TargetDir "SNAPSHOT_INFO.txt") -Encoding UTF8

Write-Host "Snapshot saved to: $TargetDir"
Get-ChildItem $TargetDir | Select-Object Name, Length
