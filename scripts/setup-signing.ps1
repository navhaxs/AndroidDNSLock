# One-time setup: creates the release signing key (if missing) and stores it as GitHub Actions secrets.
# You choose and type the password; it is never written to disk or put on a command line.
# Back up the keystore file AND the password. Losing either means installed apps can never be updated.
[CmdletBinding()]
param(
    [string]$Keystore = (Join-Path $HOME 'keystores\dnslock-release.jks'),
    [string]$Alias = 'dnslock',
    [string]$Repo = 'navhaxs/AndroidDNSLock'
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true

$keytool = @(
    (Get-Command keytool -ErrorAction SilentlyContinue).Source
    if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\keytool.exe' }
    Join-Path $env:ProgramFiles 'Android\Android Studio\jbr\bin\keytool.exe'
) | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $keytool) { throw 'keytool not found. Install a JDK or set JAVA_HOME.' }

gh auth status | Out-Null

function Read-Secret($Prompt) {
    [System.Net.NetworkCredential]::new('', (Read-Host $Prompt -AsSecureString)).Password
}

try {
    $password = Read-Secret 'Keystore password (6+ characters)'
    if ($password.Length -lt 6) { throw 'Password must be at least 6 characters.' }
    $env:DNSLOCK_KS_PASS = $password

    if (Test-Path $Keystore) {
        Write-Host "Using existing keystore: $Keystore"
        & $keytool -list -keystore $Keystore -alias $Alias '-storepass:env' DNSLOCK_KS_PASS | Out-Null
    } else {
        if ((Read-Secret 'Repeat password') -cne $password) { throw 'Passwords do not match.' }
        New-Item -ItemType Directory -Force (Split-Path $Keystore) | Out-Null
        # PKCS12 uses one password for both the store and the key.
        & $keytool -genkeypair -keystore $Keystore -storetype PKCS12 -alias $Alias `
            -keyalg RSA -keysize 4096 -validity 10000 -dname 'CN=DNS Lock' `
            '-storepass:env' DNSLOCK_KS_PASS
        Write-Host "Created keystore: $Keystore"
    }

    [Convert]::ToBase64String([IO.File]::ReadAllBytes($Keystore)) | gh secret set ANDROID_KEYSTORE_BASE64 --repo $Repo
    $password | gh secret set ANDROID_KEYSTORE_PASSWORD --repo $Repo
    $password | gh secret set ANDROID_KEY_PASSWORD --repo $Repo
    $Alias | gh secret set ANDROID_KEY_ALIAS --repo $Repo

    Write-Host "Secrets set on $Repo. Now back up $Keystore and the password."
} finally {
    Remove-Item Env:DNSLOCK_KS_PASS -ErrorAction SilentlyContinue
}
