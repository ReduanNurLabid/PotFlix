<#
  One-time setup of the fixed release signing key.

  - Asks for your keystore password (never stored in the repo), checks it against the keystore
  - Saves the RELEASE_* settings to local.properties (git-ignored) for local release builds
  - Sets the 4 GitHub Actions secrets the release workflow needs
  - Prints the key's SHA-1 and saves it to build\release-sha1.txt (needed for Google Sign-In)

  Usage (from the repo root):
    powershell -ExecutionPolicy Bypass -File scripts\setup-release-signing.ps1
  Lost the keystore password? Create a brand-new key instead (only fine because no release
  was ever signed with the old one):
    powershell -ExecutionPolicy Bypass -File scripts\setup-release-signing.ps1 -New

  KEEP THE KEYSTORE FILE AND PASSWORD SAFE (e.g. a password manager + a backup copy).
  Losing them means future versions can't be installed as updates.
#>
param(
    [string]$Keystore = "keystore.jks",
    [string]$Alias = "potflix",
    [string]$Repo = "ReduanNurLabid/PotFlix",
    [switch]$New
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$ksPath = Join-Path $root $Keystore
$keytool = "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"
if (-not (Test-Path $keytool)) { $keytool = "keytool" }

function Read-Secret([string]$prompt) {
    $s = Read-Host $prompt -AsSecureString
    [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))
}

if ($New) {
    if (Test-Path $ksPath) {
        $backup = "$ksPath.old-" + (Get-Date -Format "yyyyMMddHHmmss")
        Move-Item $ksPath $backup
        Write-Host "Old keystore moved to $backup"
    }
    $pw = Read-Secret "Choose a NEW keystore password (min 6 chars)"
    $pw2 = Read-Secret "Repeat it"
    if ($pw -ne $pw2) { throw "Passwords don't match." }
    & $keytool -genkeypair -v -keystore $ksPath -storetype PKCS12 -alias $Alias -keyalg RSA -keysize 4096 `
        -validity 36500 -storepass $pw -keypass $pw -dname "CN=PotFlix, O=PotFlix, C=BD" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "keytool failed to create the keystore." }
    $keyPw = $pw
} else {
    if (-not (Test-Path $ksPath)) { throw "Keystore not found: $ksPath (use -New to create one)" }
    $pw = Read-Secret "Keystore password for $Keystore"
    $keyPw = Read-Secret "Key password for alias '$Alias' (press Enter if same as keystore password)"
    if ([string]::IsNullOrEmpty($keyPw)) { $keyPw = $pw }
}

# Verify password + alias and read the SHA-1 / SHA-256
$out = & $keytool -list -v -keystore $ksPath -alias $Alias -storepass $pw 2>&1 | Out-String
if ($LASTEXITCODE -ne 0) { throw "Wrong password or alias.`n$out" }
$sha1 = ([regex]::Match($out, 'SHA1:\s*([0-9A-F:]+)')).Groups[1].Value
$sha256 = ([regex]::Match($out, 'SHA256:\s*([0-9A-F:]+)')).Groups[1].Value

# local.properties (git-ignored) for local release builds
$lp = Join-Path $root "local.properties"
$lines = @()
if (Test-Path $lp) { $lines = Get-Content $lp | Where-Object { $_ -notmatch '^RELEASE_(STORE_FILE|STORE_PASSWORD|KEY_ALIAS|KEY_PASSWORD)=' } }
$lines += "RELEASE_STORE_FILE=$Keystore"
$lines += "RELEASE_STORE_PASSWORD=$pw"
$lines += "RELEASE_KEY_ALIAS=$Alias"
$lines += "RELEASE_KEY_PASSWORD=$keyPw"
Set-Content -Path $lp -Value $lines -Encoding ascii

# GitHub Actions secrets
$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($ksPath))
gh secret set RELEASE_KEYSTORE_BASE64 --repo $Repo --body $b64
gh secret set RELEASE_STORE_PASSWORD --repo $Repo --body $pw
gh secret set RELEASE_KEY_ALIAS --repo $Repo --body $Alias
gh secret set RELEASE_KEY_PASSWORD --repo $Repo --body $keyPw
if ($LASTEXITCODE -ne 0) { throw "Setting GitHub secrets failed (is 'gh' logged in?)." }

$outDir = Join-Path $root "build"
New-Item -ItemType Directory -Force $outDir | Out-Null
"SHA1=$sha1`nSHA256=$sha256" | Set-Content (Join-Path $outDir "release-sha1.txt") -Encoding ascii

Write-Host ""
Write-Host "Done. GitHub secrets set, local.properties updated."
Write-Host "Release key SHA-1:   $sha1"
Write-Host "Release key SHA-256: $sha256"
Write-Host "Saved to build\release-sha1.txt"
