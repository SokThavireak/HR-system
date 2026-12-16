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
if (-not $baseUrl.StartsWith("https://")) {
    throw "APP_PUBLIC_BASE_URL must use https:// for Telegram webhook and Mini App."
}

$webhookUrl = "$baseUrl/api/v1/telegram/webhook"
$miniAppUrl = "$baseUrl/telegram"

$webhookBody = @{
    url                  = $webhookUrl
    secret_token         = $webhookSecret
    allowed_updates      = @("message")
    drop_pending_updates = $true
} | ConvertTo-Json -Compress

$webhookRes = Invoke-RestMethod -Method Post -Uri "https://api.telegram.org/bot$botToken/setWebhook" `
    -ContentType "application/json" -Body $webhookBody
Write-Output "setWebhook ok=$($webhookRes.ok) description=$($webhookRes.description)"

$menuBody = @{
    menu_button = @{
        type    = "web_app"
        text    = "Attendance"
        web_app = @{ url = $miniAppUrl }
    }
} | ConvertTo-Json -Depth 4 -Compress

$menuRes = Invoke-RestMethod -Method Post -Uri "https://api.telegram.org/bot$botToken/setChatMenuButton" `
    -ContentType "application/json" -Body $menuBody
Write-Output "setChatMenuButton ok=$($menuRes.ok)"

$info = Invoke-RestMethod -Method Get -Uri "https://api.telegram.org/bot$botToken/getWebhookInfo"
Write-Output "Webhook URL: $($info.result.url)"
Write-Output "Pending updates: $($info.result.pending_update_count)"
if ($info.result.last_error_message) {
    Write-Output "Last error: $($info.result.last_error_message)"
}
