<#
.SYNOPSIS
    Prompts locally for Razorpay Test Mode credentials using hidden input and sets them
    for the current PowerShell backend session (or an ignored backend/.env file).
.DESCRIPTION
    Run with dot-sourcing in PowerShell so environment variables apply to the current session:
      . .\backend\scripts\set-razorpay-test-env.ps1
    Never prints credentials or accepts Live Mode (non-rzp_test_) keys.
#>
[CmdletBinding()]
param(
    [switch]$WriteEnvFile
)

$ErrorActionPreference = "Stop"

function ConvertFrom-SecureStringToPlainText {
    param([Parameter(Mandatory = $true)][Security.SecureString]$SecureValue)
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($SecureValue)
    try {
        return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    }
    finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
}

$keyIdInput = (Read-Host "Enter Razorpay Test Key ID (must start with rzp_test_)").Trim()
if ([string]::IsNullOrWhiteSpace($keyIdInput) -or -not $keyIdInput.StartsWith("rzp_test_")) {
    throw "Rejected: RAZORPAY_KEY_ID must be non-empty and begin with 'rzp_test_' (Test Mode only)."
}

$keySecretSecure = Read-Host "Enter Razorpay Test Key Secret (hidden)" -AsSecureString
$webhookSecretSecure = Read-Host "Enter Razorpay Webhook Secret (hidden)" -AsSecureString

$keySecretPlain = (ConvertFrom-SecureStringToPlainText -SecureValue $keySecretSecure).Trim()
$webhookSecretPlain = (ConvertFrom-SecureStringToPlainText -SecureValue $webhookSecretSecure).Trim()

if ([string]::IsNullOrWhiteSpace($keySecretPlain) -or [string]::IsNullOrWhiteSpace($webhookSecretPlain)) {
    throw "Rejected: RAZORPAY_KEY_SECRET and RAZORPAY_WEBHOOK_SECRET must both be non-empty."
}

$env:RAZORPAY_KEY_ID = $keyIdInput
$env:RAZORPAY_KEY_SECRET = $keySecretPlain
$env:RAZORPAY_WEBHOOK_SECRET = $webhookSecretPlain
$env:RAZORPAY_API_BASE_URL = "https://api.razorpay.com/v1"
$env:RAZORPAY_TEST_MODE_ONLY = "true"

if ($WriteEnvFile) {
    $envPath = Join-Path $PSScriptRoot "..\.env"
    $lines = if (Test-Path $envPath) {
        Get-Content $envPath | Where-Object {
            $_ -notmatch '^(RAZORPAY_KEY_ID|RAZORPAY_KEY_SECRET|RAZORPAY_WEBHOOK_SECRET|RAZORPAY_API_BASE_URL|RAZORPAY_TEST_MODE_ONLY)='
        }
    } else {
        @()
    }
    $lines += @(
        "RAZORPAY_KEY_ID=$keyIdInput",
        "RAZORPAY_KEY_SECRET=$keySecretPlain",
        "RAZORPAY_WEBHOOK_SECRET=$webhookSecretPlain",
        "RAZORPAY_API_BASE_URL=https://api.razorpay.com/v1",
        "RAZORPAY_TEST_MODE_ONLY=true"
    )
    Set-Content -Path $envPath -Value $lines -Encoding UTF8
    Write-Output "Updated ignored local file: backend\.env"
}

$keySecretPlain = $null
$webhookSecretPlain = $null

Write-Output "RAZORPAY_KEY_ID: PRESENT (starts_with_rzp_test=True)"
Write-Output "RAZORPAY_KEY_SECRET: PRESENT (redacted)"
Write-Output "RAZORPAY_WEBHOOK_SECRET: PRESENT (redacted)"
Write-Output "RAZORPAY_API_BASE_URL: https://api.razorpay.com/v1"
Write-Output "RAZORPAY_TEST_MODE_ONLY: true"
