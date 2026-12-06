#requires -Version 5.1
<#
.SYNOPSIS
    source-api dosyalarinin Mihon'daki kopyalariyla birebir ayni oldugunu dogrular.

.DESCRIPTION
    Sabit referans commit'ten dosyalari indirir ve yerel dosyalarla SHA-256
    karsilastirmasi yapar. source-api/build.gradle.kts bilincli olarak bu
    projeye uyarlandigi icin karsilastirma disinda tutulur.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File tools/verify-source-api.ps1
#>
param(
    [string]$Commit = "200ec95c0f7ef7316244fb7c1b61ea9a0ef99ed2",
    [string]$Repo = "mihonapp/mihon"
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$tempDir = Join-Path ([System.IO.Path]::GetTempPath()) ("panelceviri-source-api-" + [guid]::NewGuid().ToString("N").Substring(0, 8))
New-Item -ItemType Directory -Force -Path $tempDir | Out-Null

$files = @(
    "consumer-proguard.pro",
    "src/main/AndroidManifest.xml",
    "src/main/kotlin/eu/kanade/tachiyomi/source/CatalogueSource.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/ConfigurableSource.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/Source.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/SourceFactory.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/UnmeteredSource.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/Filter.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/FilterList.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/MangasPage.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/Page.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/SChapter.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/SChapterImpl.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/SManga.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/SMangaImpl.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/SMangaUpdate.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/model/UpdateStrategy.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/online/HttpSource.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/online/ParsedHttpSource.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/source/online/ResolvableSource.kt",
    "src/main/kotlin/eu/kanade/tachiyomi/util/JsoupExtensions.kt"
)

$failures = 0
$checked = 0

foreach ($relative in $files) {
    $remotePath = "source-api/$relative"
    $url = "https://raw.githubusercontent.com/$Repo/$Commit/$remotePath"
    $localPath = Join-Path $repoRoot ("source-api/" + ($relative -replace '/', '\'))

    if (-not (Test-Path $localPath)) {
        Write-Output ("MISSING  {0}" -f $relative)
        $failures++
        continue
    }

    $downloadPath = Join-Path $tempDir ($relative -replace '/', '_')
    try {
        Invoke-WebRequest -Uri $url -OutFile $downloadPath -UseBasicParsing -TimeoutSec 60
    } catch {
        Write-Output ("DOWNLOAD-FAIL {0}" -f $relative)
        $failures++
        continue
    }

    $remoteHash = (Get-FileHash $downloadPath -Algorithm SHA256).Hash
    $localHash = (Get-FileHash $localPath -Algorithm SHA256).Hash
    $checked++

    if ($remoteHash -eq $localHash) {
        Write-Output ("SAME     {0}" -f $relative)
    } else {
        Write-Output ("DIFF     {0}" -f $relative)
        $failures++
    }
}

Remove-Item -Recurse -Force $tempDir -ErrorAction SilentlyContinue

Write-Output ""
Write-Output ("Referans: {0} @ {1}" -f $Repo, $Commit)
Write-Output ("Karsilastirilan: {0}, fark/hata: {1}" -f $checked, $failures)
Write-Output "Not: source-api/build.gradle.kts bu projeye uyarlandigi icin karsilastirilmaz."

if ($failures -gt 0) {
    exit 1
}
exit 0
