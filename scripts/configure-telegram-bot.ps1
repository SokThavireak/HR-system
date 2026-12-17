# Configures the private HR_System Telegram test bot webhook and Mini App menu button.
# Requires environment variables:
#   APP_TELEGRAM_BOT_TOKEN      - BotFather token (never echoed)
#   APP_TELEGRAM_WEBHOOK_SECRET - Secret header value (1-256 chars: A-Za-z0-9_-)
#   APP_PUBLIC_BASE_URL         - Approved HTTPS backend origin
#   APP_TELEGRAM_MINI_APP_URL   - Optional separate frontend URL including /telegram
# Use -CommandsOnly after backend upgrades to preserve the webhook and Mini App.
param([switch]$CommandsOnly)

$ErrorActionPreference = "Stop"

$botToken = $env:APP_TELEGRAM_BOT_TOKEN
if (!$botToken) { throw "Set APP_TELEGRAM_BOT_TOKEN first." }
$VerbosePreference = 'SilentlyContinue'
$DebugPreference = 'SilentlyContinue'

function Set-PrivateAttendanceCommands {
    $commands = @(
        @{ command = 'start'; description = 'Open the attendance menu' }
        @{ command = 'login'; description = 'Connect your HR account' }
        @{ command = 'checkin'; description = 'Check in at your worksite' }
        @{ command = 'checkout'; description = 'Check out at your worksite' }
        @{ command = 'gps'; description = 'Use phone GPS in the Mini App' }
        @{ command = 'history'; description = 'View your attendance history' }
        @{ command = 'cancel'; description = 'Cancel a location request' }
        @{ command = 'logout'; description = 'Disconnect your HR account' }
    )
    $scope = @{ type = 'all_private_chats' }
    $body = @{ commands = $commands; scope = $scope } | ConvertTo-Json -Depth 4 -Compress
    $api = "https://api.telegram.org/bot$botToken"
    try {
        $result = Invoke-RestMethod -Method Post -Uri "$api/setMyCommands" -ContentType "application/json" -Body $body
        if (!$result.ok) { throw "Command registration failed" }
        $query = @{ scope = $scope } | ConvertTo-Json -Compress
        $saved = Invoke-RestMethod -Method Post -Uri "$api/getMyCommands" -ContentType "application/json" -Body $query
        if (!$saved.ok -or ($saved.result.command -join ',') -ne ($commands.command -join ',')) {
            throw "Verification failed"
        }
        Write-Output "Private attendance commands verified."
    } catch {
        throw "Unable to configure private Telegram commands. Check bot settings privately."
    }
}

if ($CommandsOnly) {
    Set-PrivateAttendanceCommands
    return
}

$webhookSecret = $env:APP_TELEGRAM_WEBHOOK_SECRET
$baseUrl = ($env:APP_PUBLIC_BASE_URL -replace '/+$', '')

if ([string]::IsNullOrWhiteSpace($botToken) -or [string]::IsNullOrWhiteSpace($webhookSecret) -or [string]::IsNullOrWhiteSpace($baseUrl)) {
    throw "Set APP_TELEGRAM_BOT_TOKEN, APP_TELEGRAM_WEBHOOK_SECRET, and APP_PUBLIC_BASE_URL in the environment first."
}
$origin = $null
if (-not [Uri]::TryCreate($baseUrl, [UriKind]::Absolute, [ref]$origin) -or
    $origin.Scheme -ne 'https' -or !$origin.Host -or $origin.UserInfo -or
    $origin.AbsolutePath -ne '/' -or $origin.Query -or $origin.Fragment -or
    $baseUrl -notmatch '^https://[^/@?#\\\s]+$') {
    throw "APP_PUBLIC_BASE_URL must use https:// for Telegram webhook and Mini App."
}

$webhookUrl = "$baseUrl/api/v1/telegram/webhook"
$miniAppUrl = "$baseUrl/telegram"
if ($env:APP_TELEGRAM_MINI_APP_URL) {
    $miniAppUrl = $env:APP_TELEGRAM_MINI_APP_URL -replace '(?<!:)/{2,}', '/'
    if ($miniAppUrl -notmatch '^https://[^/@?#\\\s]+/(telegram|mini-app)/?$') {
        throw "APP_TELEGRAM_MINI_APP_URL must use an HTTPS frontend URL ending in /telegram or /mini-app."
    }
}

$webhookBody = @{
    url                  = $webhookUrl
    secret_token         = $webhookSecret
    allowed_updates      = @("message")
    drop_pending_updates = $false
} | ConvertTo-Json -Compress

# Never expose Bot API request URIs or raw provider responses in setup output.
$operation = 'setWebhook'
try {
    $webhookRes = Invoke-RestMethod -Method Post -Uri "https://api.telegram.org/bot$botToken/setWebhook" `
        -ContentType "application/json" -Body $webhookBody
    if (!$webhookRes.ok) { throw "Request failed" }
    Write-Output "Webhook configured."
    $operation = "setChatMenuButton"

    $menuBody = @{
        menu_button = @{
            type    = "web_app"
            text    = "Attendance"
            web_app = @{ url = $miniAppUrl }
        }
    } | ConvertTo-Json -Depth 4 -Compress

    $menuRes = Invoke-RestMethod -Method Post -Uri "https://api.telegram.org/bot$botToken/setChatMenuButton" `
        -ContentType "application/json" -Body $menuBody
    if (!$menuRes.ok) { throw "Request failed" }
    Write-Output "Menu configured."
    $operation = "getWebhookInfo"

    $info = Invoke-RestMethod -Method Get -Uri "https://api.telegram.org/bot$botToken/getWebhookInfo"
    if (!$info.ok -or $info.result.url -ne $webhookUrl) { throw "Verification failed" }
    Write-Output "Webhook URL verified."
} catch {
    throw "Telegram setup failed at $operation. Check the test bot configuration privately."
}
Set-PrivateAttendanceCommands
