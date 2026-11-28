<#
  PotFlix server probe: run this on YOUR ISP's network to help add your media server.

  It only reads public directory pages (like your browser does), works out what kind of
  server it is, and writes a short report you can paste into a GitHub issue.
  Nothing is uploaded anywhere by this script.

  Usage (Windows PowerShell, from the PotFlix folder or wherever you saved this file):
    powershell -ExecutionPolicy Bypass -File probe-server.ps1 -Url "http://172.16.50.7/"
  Then open the "server-report.md" it creates and paste it into:
    https://github.com/ReduanNurLabid/PotFlix/issues/new?template=new-server.yml
#>
param(
    [Parameter(Mandatory = $true)][string]$Url,
    [int]$SampleFolders = 3,
    [string]$Out = "server-report.md"
)
$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
if (-not $Url.EndsWith("/")) { $Url += "/" }
$videoExt = '\.(mkv|mp4|avi|webm|ts|m4v|mov)$'

function Get-Page([string]$u) {
    $sw = [Diagnostics.Stopwatch]::StartNew()
    try {
        $r = Invoke-WebRequest -Uri $u -UseBasicParsing -TimeoutSec 15
        return @{ ok = $true; status = [int]$r.StatusCode; html = $r.Content; ms = $sw.ElapsedMilliseconds }
    } catch {
        $code = $null
        if ($_.Exception.Response) { $code = [int]$_.Exception.Response.StatusCode }
        return @{ ok = $false; status = $code; html = ""; ms = $sw.ElapsedMilliseconds; error = $_.Exception.Message }
    }
}

function Get-Links([string]$html, [string]$base) {
    $links = @()
    foreach ($m in [regex]::Matches($html, '<a[^>]+href="([^"#?][^"]*)"[^>]*>([^<]*)</a>(?:</td><td class="fb-d">([^<]*))?')) {
        $href = $m.Groups[1].Value
        $text = [Net.WebUtility]::HtmlDecode($m.Groups[2].Value).Trim()
        if (-not $text -or $text -eq "Parent Directory" -or $href -eq "../" -or $href -match '^(https?:)?//[^/]*(larsjung|browsehappy)') { continue }
        try { $abs = [Uri]::new([Uri]$base, $href).AbsoluteUri } catch { continue }
        if (-not $abs.StartsWith(([Uri]$base).GetLeftPart([UriPartial]::Authority))) { continue }
        $links += [pscustomobject]@{ name = $text; url = $abs; isDir = $abs.EndsWith("/"); modified = $m.Groups[3].Value }
    }
    $links | Sort-Object url -Unique
}

$report = New-Object System.Collections.Generic.List[string]
$report.Add("## PotFlix server probe")
$report.Add("")
$report.Add("- URL: ``$Url``")
$report.Add("- Date: $(Get-Date -Format 'yyyy-MM-dd HH:mm')")

$root = Get-Page $Url
$report.Add("- Root page: HTTP $($root.status), $($root.ms) ms")
if (-not $root.ok) { $report.Add("- Error: $($root.error)") }

# What kind of server is it?
$type = "unknown"
if ($root.html -match 'h5ai') { $type = "h5ai directory listing (same kind as DhakaFlix: supported)" }
elseif ($root.html -match '<title>Index of') { $type = "Apache/nginx 'Index of' listing (simple HTML directory)" }
elseif ($root.html -match 'emby|jellyfin') { $type = "Emby/Jellyfin (media server with an API)" }
$alist = Get-Page ($Url.TrimEnd('/') + "/api/public/settings")
if ($alist.ok -and $alist.html -match '"code"\s*:\s*200') { $type = "AList (same kind as Nagordola: supported)" }
$report.Add("- Detected type: **$type**")
$report.Add("")

$links = @(Get-Links $root.html $Url)
$hasDates = @($links | Where-Object { $_.modified }).Count -gt 0
$report.Add("- Shows modified dates per folder: **$hasDates** (lets PotFlix sync only what changed)")
$report.Add("")
$report.Add("### Top-level folders")
$report.Add('```')
$links | Where-Object { $_.isDir } | Select-Object -First 60 | ForEach-Object { $report.Add("$($_.name)    $($_.modified)    $($_.url)") }
$report.Add('```')

# Peek into a few folders, two levels deep, to learn the layout (years? letters? languages?)
$sampleVideo = $null
foreach ($dir in ($links | Where-Object { $_.isDir } | Select-Object -First $SampleFolders)) {
    $p = Get-Page $dir.url
    $sub = @(Get-Links $p.html $dir.url)
    $report.Add("")
    $report.Add("### Inside ``$($dir.name)`` ($($sub.Count) entries)")
    $report.Add('```')
    $sub | Select-Object -First 15 | ForEach-Object { $report.Add("$(if ($_.isDir) {'[dir] '} else {'      '})$($_.name)    $($_.modified)") }
    $report.Add('```')
    $firstDir = $sub | Where-Object { $_.isDir } | Select-Object -First 1
    if ($firstDir) {
        $p2 = Get-Page $firstDir.url
        $sub2 = @(Get-Links $p2.html $firstDir.url)
        $report.Add("Inside ``$($firstDir.name)``:")
        $report.Add('```')
        $sub2 | Select-Object -First 10 | ForEach-Object { $report.Add("$(if ($_.isDir) {'[dir] '} else {'      '})$($_.name)") }
        $report.Add('```')
        if (-not $sampleVideo) {
            $sampleVideo = $sub2 | Where-Object { -not $_.isDir -and $_.url -match $videoExt } | Select-Object -First 1
            if (-not $sampleVideo) {
                $deeper = $sub2 | Where-Object { $_.isDir } | Select-Object -First 1
                if ($deeper) {
                    $p3 = Get-Page $deeper.url
                    $sampleVideo = @(Get-Links $p3.html $deeper.url) | Where-Object { -not $_.isDir -and $_.url -match $videoExt } | Select-Object -First 1
                }
            }
        }
    }
}

$report.Add("")
if ($sampleVideo) {
    try {
        $h = Invoke-WebRequest -Uri $sampleVideo.url -Method Head -UseBasicParsing -TimeoutSec 15
        $report.Add("### Sample video")
        $report.Add("- ``$($sampleVideo.url)``")
        $report.Add("- HTTP $([int]$h.StatusCode), type ``$($h.Headers['Content-Type'])``, size $([math]::Round([int64]$h.Headers['Content-Length'] / 1MB)) MB, range requests: ``$($h.Headers['Accept-Ranges'])``")
    } catch {
        $report.Add("- Sample video HEAD failed: $($_.Exception.Message)")
    }
} else {
    $report.Add("- No video file found in the sampled folders (try -SampleFolders 6, or paste one video link by hand).")
}

$report | Set-Content -Path $Out -Encoding utf8
Write-Host ($report -join "`n")
Write-Host ""
Write-Host "Report saved to $((Resolve-Path $Out).Path). Paste it into a 'New server' issue on GitHub."
