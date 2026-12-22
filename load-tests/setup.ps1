param(
    [string]$Gateway = "http://localhost:8080",
    [string]$AdminKey = "change-me-admin-key",
    [string]$Upstream = "http://localhost:8081"
)

$headers = @{ "X-Admin-Key" = $AdminKey }

function Get-ClientId($name) {
    $all = Invoke-RestMethod -Method Get -Uri "$Gateway/admin/clients" -Headers $headers
    foreach ($c in $all) { if ($c.name -eq $name) { return $c.id } }
    return $null
}

function Ensure-Client($name, $prefix, $extra) {
    $id = Get-ClientId $name
    if ($id) { Write-Host "client '$name' exists (id $id)"; return $id }
    $body = @{ name = $name; pathPrefix = $prefix; baseUrl = $Upstream } + $extra
    $created = Invoke-RestMethod -Method Post -Uri "$Gateway/admin/clients" -Headers $headers `
        -ContentType "application/json" -Body ($body | ConvertTo-Json)
    Write-Host "created client '$name' (id $($created.id))"
    return $created.id
}

$big = @{ rateLimitCapacity = 100000; rateLimitRefillPerSec = 100000 }

$open    = Ensure-Client "lt-open"    "/lt"  $big
$cached  = Ensure-Client "lt-cached"  "/ltc" ($big + @{ cacheTtlSeconds = 30 })
$limited = Ensure-Client "lt-limited" "/ltl" @{ rateLimitCapacity = 50; rateLimitRefillPerSec = 50 }
$auth    = Ensure-Client "lt-auth"    "/lta" ($big + @{ authType = "API_KEY" })

$key = Invoke-RestMethod -Method Post -Uri "$Gateway/admin/clients/$auth/api-keys" -Headers $headers `
    -ContentType "application/json" -Body (@{ label = "load-test" } | ConvertTo-Json)
$env:LT_API_KEY = $key.key
Write-Host "API key stored in `$env:LT_API_KEY for this terminal session"

Start-Sleep -Seconds 3
curl.exe -s -o NUL -w "lt-open    %{http_code}`n" http://localhost:8080/lt/hello
curl.exe -s -o NUL -w "lt-cached  %{http_code}`n" http://localhost:8080/ltc/time
curl.exe -s -o NUL -w "lt-limited %{http_code}`n" http://localhost:8080/ltl/hello
curl.exe -s -o NUL -w "lt-auth    %{http_code}`n" -H "X-API-Key: $($key.key)" http://localhost:8080/lta/hello