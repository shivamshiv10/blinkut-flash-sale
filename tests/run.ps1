param(
  [string]$BaseUrl = $(if ($env:BASE_URL) { $env:BASE_URL } else { "https://8-231-122-220.nip.io" })
)

$ErrorActionPreference = "Stop"
$script:PassCount = 0
$script:FailCount = 0
$WorkDir = Join-Path $env:TEMP "blinkut-tests"
$RunId = [guid]::NewGuid().ToString("N").Substring(0, 8)
New-Item -ItemType Directory -Force -Path $WorkDir | Out-Null

function Write-JsonFile([string]$Name, [string]$Json) {
  $path = Join-Path $WorkDir $Name
  [IO.File]::WriteAllText($path, $Json)
  return $path
}

function Invoke-Api {
  param(
    [string]$Method,
    [string]$Path,
    [string]$Token,
    [string]$BodyFile,
    [hashtable]$Headers
  )

  $args = @("-s", "-m", "20", "-w", "`nHTTPSTATUS:%{http_code}", "-X", $Method, "$BaseUrl$Path")
  if ($Token) {
    $args += @("-H", "Authorization: Bearer $Token")
  }
  if ($BodyFile) {
    $args += @("-H", "Content-Type: application/json", "--data-binary", "@$BodyFile")
  }
  if ($Headers) {
    foreach ($key in $Headers.Keys) {
      $args += @("-H", "$key`: $($Headers[$key])")
    }
  }

  $raw = & curl.exe @args
  $text = ($raw | Out-String).Trim()
  $status = 0
  $body = $text
  if ($text -match "HTTPSTATUS:(\d+)\s*$") {
    $status = [int]$Matches[1]
    $body = ($text -replace "HTTPSTATUS:\d+\s*$", "").Trim()
  }
  return @{ Status = $status; Body = $body }
}

function Read-Json([string]$Body) {
  if ([string]::IsNullOrWhiteSpace($Body)) {
    return $null
  }
  return $Body | ConvertFrom-Json
}

function Assert-True([string]$Name, [bool]$Condition, [string]$Detail) {
  if ($Condition) {
    $script:PassCount++
    Write-Host "PASS  $Name"
  } else {
    $script:FailCount++
    Write-Host "FAIL  $Name"
    if ($Detail) {
      Write-Host "      $Detail"
    }
  }
}

function Setup-Case([int]$Stock, [int]$Users, [string]$ProductId) {
  $file = Write-JsonFile "setup.json" (@{
    store_id = "s1"
    product_id = $ProductId
    stock = $Stock
    users = $Users
  } | ConvertTo-Json -Compress)
  $res = Invoke-Api -Method POST -Path "/api/eval/setup" -BodyFile $file
  if ($res.Status -ne 200) {
    throw "Setup failed for $ProductId : $($res.Status) $($res.Body)"
  }
  return (Read-Json $res.Body).users
}

function Reserve([string]$Token, [string]$ProductId) {
  $file = Write-JsonFile "reserve.json" (@{
    store_id = "s1"
    product_id = $ProductId
    qty = 1
  } | ConvertTo-Json -Compress)
  return Invoke-Api -Method POST -Path "/api/cart/reserve" -Token $Token -BodyFile $file
}

function Checkout([string]$Token, [string]$ReservationId, [string]$Key, [string]$Outcome) {
  $file = Write-JsonFile "checkout.json" (@{ reservation_id = $ReservationId } | ConvertTo-Json -Compress)
  $headers = @{ "Idempotency-Key" = $Key }
  if ($Outcome) {
    $headers["X-Payment-Outcome"] = $Outcome
  }
  return Invoke-Api -Method POST -Path "/api/checkout" -Token $Token -BodyFile $file -Headers $headers
}

function Get-Order([string]$Token, [string]$OrderId) {
  return Invoke-Api -Method GET -Path "/api/orders/$OrderId" -Token $Token
}

function Wait-OrderStatus([string]$Token, [string]$OrderId, [string]$Wanted, [int]$Tries) {
  for ($i = 0; $i -lt $Tries; $i++) {
    $res = Get-Order -Token $Token -OrderId $OrderId
    if ($res.Status -eq 200) {
      $status = (Read-Json $res.Body).status
      if ($status -eq $Wanted) {
        return $res
      }
    }
    Start-Sleep -Milliseconds 500
  }
  return Get-Order -Token $Token -OrderId $OrderId
}

function Get-CatalogProduct([string]$Token, [string]$ProductId) {
  $res = Invoke-Api -Method GET -Path "/api/stores/s1/products" -Token $Token
  if ($res.Status -ne 200) {
    return $null
  }
  $products = (Read-Json $res.Body).products
  return $products | Where-Object { $_.product_id -eq $ProductId } | Select-Object -First 1
}

function Wait-CatalogAvailable([string]$Token, [string]$ProductId, [int]$Wanted, [int]$Tries) {
  for ($i = 0; $i -lt $Tries; $i++) {
    $product = Get-CatalogProduct -Token $Token -ProductId $ProductId
    if ($product -and [int]$product.available -eq $Wanted) {
      return $product
    }
    Start-Sleep -Milliseconds 500
  }
  return Get-CatalogProduct -Token $Token -ProductId $ProductId
}

Write-Host "Blinkut automated tests"
Write-Host "BASE_URL=$BaseUrl"
Write-Host ""

$health = Invoke-Api -Method GET -Path "/actuator/health"
Assert-True "health is UP" ($health.Status -eq 200 -and $health.Body -match '"status"\s*:\s*"UP"') $health.Body

$noAuth = Reserve -Token $null -ProductId "p-auth"
Assert-True "reserve without token returns 401" ($noAuth.Status -eq 401) "$($noAuth.Status) $($noAuth.Body)"

$soldUsers = Setup-Case -Stock 1 -Users 2 -ProductId "p-sold"
$first = Reserve -Token $soldUsers[0].token -ProductId "p-sold"
$second = Reserve -Token $soldUsers[1].token -ProductId "p-sold"
Assert-True "first reserve succeeds" ($first.Status -eq 200 -and (Read-Json $first.Body).reservation_id) "$($first.Status) $($first.Body)"
Assert-True "second reserve is sold out 409" ($second.Status -eq 409) "$($second.Status) $($second.Body)"

$idemUsers = Setup-Case -Stock 3 -Users 1 -ProductId "p-idem"
$idemReserve = Reserve -Token $idemUsers[0].token -ProductId "p-idem"
$idemRid = (Read-Json $idemReserve.Body).reservation_id
$check1 = Checkout -Token $idemUsers[0].token -ReservationId $idemRid -Key "idem-$RunId" -Outcome "SUCCESS"
$check2 = Checkout -Token $idemUsers[0].token -ReservationId $idemRid -Key "idem-$RunId" -Outcome "SUCCESS"
$id1 = (Read-Json $check1.Body).id
$id2 = (Read-Json $check2.Body).id
Assert-True "checkout returns order id" ($check1.Status -eq 200 -and $id1) "$($check1.Status) $($check1.Body)"
Assert-True "same Idempotency-Key returns same order" ($check2.Status -eq 200 -and $id1 -eq $id2) "first=$id1 second=$id2 body=$($check2.Body)"
$confirmed = Wait-OrderStatus -Token $idemUsers[0].token -OrderId $id1 -Wanted "CONFIRMED" -Tries 20
Assert-True "successful payment confirms order" ((Read-Json $confirmed.Body).status -eq "CONFIRMED") $confirmed.Body

$missingKeyUsers = Setup-Case -Stock 2 -Users 1 -ProductId "p-key"
$missingReserve = Reserve -Token $missingKeyUsers[0].token -ProductId "p-key"
$missingRid = (Read-Json $missingReserve.Body).reservation_id
$missingFile = Write-JsonFile "checkout.json" (@{ reservation_id = $missingRid } | ConvertTo-Json -Compress)
$missingKey = Invoke-Api -Method POST -Path "/api/checkout" -Token $missingKeyUsers[0].token -BodyFile $missingFile
Assert-True "checkout without Idempotency-Key returns 400" ($missingKey.Status -eq 400) "$($missingKey.Status) $($missingKey.Body)"

$failUsers = Setup-Case -Stock 2 -Users 1 -ProductId "p-fail"
$failReserve = Reserve -Token $failUsers[0].token -ProductId "p-fail"
$failRid = (Read-Json $failReserve.Body).reservation_id
$failCheckout = Checkout -Token $failUsers[0].token -ReservationId $failRid -Key "fail-$RunId" -Outcome "FAIL"
$failOrderId = (Read-Json $failCheckout.Body).id
$failOrder = Wait-OrderStatus -Token $failUsers[0].token -OrderId $failOrderId -Wanted "FAILED" -Tries 20
Assert-True "payment FAIL marks order FAILED" ((Read-Json $failOrder.Body).status -eq "FAILED") $failOrder.Body
$failCatalog = Wait-CatalogAvailable -Token $failUsers[0].token -ProductId "p-fail" -Wanted 2 -Tries 20
Assert-True "payment FAIL puts stock back" ($failCatalog -and [int]$failCatalog.available -eq 2) (($failCatalog | ConvertTo-Json -Compress))

$timeoutUsers = Setup-Case -Stock 2 -Users 1 -ProductId "p-timeout"
$timeoutReserve = Reserve -Token $timeoutUsers[0].token -ProductId "p-timeout"
$timeoutRid = (Read-Json $timeoutReserve.Body).reservation_id
$timeoutCheckout = Checkout -Token $timeoutUsers[0].token -ReservationId $timeoutRid -Key "timeout-$RunId" -Outcome "TIMEOUT"
$timeoutOrderId = (Read-Json $timeoutCheckout.Body).id
$cancelled = Wait-OrderStatus -Token $timeoutUsers[0].token -OrderId $timeoutOrderId -Wanted "CANCELLED" -Tries 30
Assert-True "payment TIMEOUT cancels order" ((Read-Json $cancelled.Body).status -eq "CANCELLED") $cancelled.Body
$timeoutCatalog = Wait-CatalogAvailable -Token $timeoutUsers[0].token -ProductId "p-timeout" -Wanted 2 -Tries 20
Assert-True "payment TIMEOUT puts stock back" ($timeoutCatalog -and [int]$timeoutCatalog.available -eq 2) (($timeoutCatalog | ConvertTo-Json -Compress))

Write-Host ""
Write-Host "Passed: $script:PassCount"
Write-Host "Failed: $script:FailCount"
if ($script:FailCount -gt 0) {
  exit 1
}
