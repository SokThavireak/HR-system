# Configures the private HR_System Telegram test bot webhook and Mini App menu button.
# Requires environment variables:
#   APP_TELEGRAM_BOT_TOKEN      - BotFather token (never echoed)
#   APP_TELEGRAM_WEBHOOK_SECRET - Secret header value (1-256 chars: A-Za-z0-9_-)
#   APP_PUBLIC_BASE_URL         - Approved HTTPS origin (e.g., https://demo.example.com)

$ErrorActionPreference = "Stop"

$botToken = $env:APP_TELEGRAM_BOT_TOKEN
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

$webhookBody = @{
    url                  = $webhookUrl
    secret_token         = $webhookSecret
    allowed_updates      = @("message")
    drop_pending_updates = $false
} | ConvertTo-Json -Compress

# Never expose Bot API request URIs or raw provider responses in setup output.
$VerbosePreference = 'SilentlyContinue'
$DebugPreference = 'SilentlyContinue'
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
