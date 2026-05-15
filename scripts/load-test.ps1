param(
    # 服务地址，默认压测本机 8080 端口。
    [string]$BaseUrl = "http://127.0.0.1:8080",

    # 并发请求数，可传 10、50、100 等。
    [int]$Concurrency = 10,

    # 任务完成最长等待秒数。
    [int]$TimeoutSeconds = 30,

    # 测试使用的 SM4 密钥，需满足 16 字符。
    [string]$Sm4Key = "2123433411630000"
)

$ErrorActionPreference = "Stop"

function New-TestRequest {
    param(
        [int]$Index,
        [string]$Key
    )

    # 交替组合字段，模拟不同类型的请求。
    $fieldSets = @(
        @("phone", "user_code"),
        @("email", "serial_no", "name"),
        @("business_key", "device_id"),
        @("phone", "user_code", "email"),
        @("secret_code", "trans_id", "id_card")
    )

    $selectedFields = $fieldSets[$Index % $fieldSets.Count]
    return @{
        requestId = "REQ_LOAD_{0:0000}" -f $Index
        sm4Key = $Key
        ip = "127.0.0.1"
        fieldsToEncrypt = $selectedFields
    }
}

function Wait-JobStatus {
    param(
        [string]$BaseUrl,
        [string]$RequestId,
        [int]$TimeoutSeconds
    )

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $status = Invoke-RestMethod -Uri "$BaseUrl/debug/job/$RequestId" -Method Get
            if ($status.state -eq "SUCCEEDED" -or $status.state -eq "FAILED") {
                return $status
            }
        } catch {
            # 请求刚入队或服务繁忙时，短暂查询失败可继续重试。
        }
        Start-Sleep -Milliseconds 200
    }

    throw "等待任务超时: $RequestId"
}

function Get-Percentile {
    param(
        [double[]]$Values,
        [double]$Percent
    )

    if (-not $Values -or $Values.Count -eq 0) {
        return 0
    }

    $sorted = $Values | Sort-Object
    $position = [Math]::Ceiling(($Percent / 100.0) * $sorted.Count) - 1
    $position = [Math]::Max(0, [Math]::Min($position, $sorted.Count - 1))
    return [Math]::Round($sorted[$position], 2)
}

Write-Host "开始压测: baseUrl=$BaseUrl concurrency=$Concurrency timeout=${TimeoutSeconds}s"

$jobs = @()
$submitResults = New-Object System.Collections.Generic.List[object]

for ($i = 1; $i -le $Concurrency; $i++) {
    $request = New-TestRequest -Index $i -Key $Sm4Key
    $jsonBody = $request | ConvertTo-Json -Depth 4 -Compress

    $job = Start-Job -ArgumentList $BaseUrl, $jsonBody, $request.requestId, $TimeoutSeconds -ScriptBlock {
        param($BaseUrl, $JsonBody, $RequestId, $TimeoutSeconds)

        $result = [ordered]@{
            requestId = $RequestId
            submitOk = $false
            submitMs = 0
            state = "UNKNOWN"
            queueWaitMs = 0
            computeMs = 0
            writeMs = 0
            totalMs = 0
            outputFile = ""
            error = ""
        }

        try {
            $submitWatch = [System.Diagnostics.Stopwatch]::StartNew()
            Invoke-RestMethod -Uri "$BaseUrl/encrypt" -Method Post -ContentType "application/json" -Body $JsonBody | Out-Null
            $submitWatch.Stop()
            $result.submitOk = $true
            $result.submitMs = $submitWatch.ElapsedMilliseconds

            $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
            while ((Get-Date) -lt $deadline) {
                try {
                    $status = Invoke-RestMethod -Uri "$BaseUrl/debug/job/$RequestId" -Method Get
                    if ($status.state -eq "SUCCEEDED" -or $status.state -eq "FAILED") {
                        $result.state = $status.state
                        $result.queueWaitMs = $status.queueWaitMs
                        $result.computeMs = $status.computeMs
                        $result.writeMs = $status.writeMs
                        $result.totalMs = $status.totalMs
                        $result.outputFile = $status.outputFile
                        break
                    }
                } catch {
                    # 状态查询偶发失败时继续轮询。
                }
                Start-Sleep -Milliseconds 200
            }

            if ($result.state -eq "UNKNOWN") {
                throw "等待任务状态超时"
            }
        } catch {
            $result.error = $_.Exception.Message
            if ($result.state -eq "UNKNOWN") {
                $result.state = "FAILED"
            }
        }

        [PSCustomObject]$result
    }

    $jobs += $job
}

$completed = Receive-Job -Job $jobs -Wait -AutoRemoveJob
$completed | ForEach-Object { [void]$submitResults.Add($_) }

$successCount = ($submitResults | Where-Object { $_.state -eq "SUCCEEDED" }).Count
$failedCount = ($submitResults | Where-Object { $_.state -ne "SUCCEEDED" }).Count
$submitMsValues = @($submitResults | ForEach-Object { [double]$_.submitMs })
$totalMsValues = @($submitResults | Where-Object { $_.state -eq "SUCCEEDED" } | ForEach-Object { [double]$_.totalMs })
$queueMsValues = @($submitResults | Where-Object { $_.state -eq "SUCCEEDED" } | ForEach-Object { [double]$_.queueWaitMs })
$computeMsValues = @($submitResults | Where-Object { $_.state -eq "SUCCEEDED" } | ForEach-Object { [double]$_.computeMs })
$writeMsValues = @($submitResults | Where-Object { $_.state -eq "SUCCEEDED" } | ForEach-Object { [double]$_.writeMs })

Write-Host ""
Write-Host "压测结果摘要"
Write-Host "----------------------------------------"
Write-Host ("请求总数   : {0}" -f $Concurrency)
Write-Host ("成功数     : {0}" -f $successCount)
Write-Host ("失败数     : {0}" -f $failedCount)
Write-Host ("提交 P50   : {0} ms" -f (Get-Percentile -Values $submitMsValues -Percent 50))
Write-Host ("总耗时 P50 : {0} ms" -f (Get-Percentile -Values $totalMsValues -Percent 50))
Write-Host ("总耗时 P95 : {0} ms" -f (Get-Percentile -Values $totalMsValues -Percent 95))
Write-Host ("总耗时 P99 : {0} ms" -f (Get-Percentile -Values $totalMsValues -Percent 99))
Write-Host ("排队 P95   : {0} ms" -f (Get-Percentile -Values $queueMsValues -Percent 95))
Write-Host ("计算 P95   : {0} ms" -f (Get-Percentile -Values $computeMsValues -Percent 95))
Write-Host ("写盘 P95   : {0} ms" -f (Get-Percentile -Values $writeMsValues -Percent 95))

$failed = $submitResults | Where-Object { $_.state -ne "SUCCEEDED" }
if ($failed.Count -gt 0) {
    Write-Host ""
    Write-Host "失败请求明细"
    Write-Host "----------------------------------------"
    $failed | Select-Object requestId, state, error | Format-Table -AutoSize
}

Write-Host ""
Write-Host "前 10 条任务结果"
Write-Host "----------------------------------------"
$submitResults |
    Sort-Object requestId |
    Select-Object -First 10 requestId, state, submitMs, queueWaitMs, computeMs, writeMs, totalMs |
    Format-Table -AutoSize
