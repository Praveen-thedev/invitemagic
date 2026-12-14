param([switch]$KeepDemo)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).ProviderPath
$drillArea = (New-Item -Force -ItemType Directory "$root/target/restore-drill").FullName
$work = (New-Item -ItemType Directory -Path "$drillArea/demo-run-$([guid]::NewGuid().ToString('N'))").FullName
Set-Content -LiteralPath "$drillArea/latest-run.txt" -Value $work
Set-Location -LiteralPath $root
$mysql = 'C:/Program Files/MySQL/MySQL Server 8.4/bin/mysqld.exe'
$cp = 'target/test-classes;target/classes;' + (Get-Content target/release-classpath.txt -Raw).Trim()
$fixturePort = 13384
$port = 18196
$management = 18197
$listeners = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
foreach ($candidate in $fixturePort,$port,$management) {
    if ($candidate -in $listeners) { throw "Fixture port $candidate occupied" }
}
$data = (New-Item -ItemType Directory "$work/mysql").FullName
$env:INVITEMAGIC_TEST_MYSQL_DATADIR = $data
$env:INVITEMAGIC_TEST_MYSQL_PORT = "$fixturePort"
$env:SPRING_DATASOURCE_USERNAME = 'root'
$env:SPRING_APPLICATION_JSON = '{"spring":{"datasource":{"password":""}},"app":{"billing":{"mode":"DISABLED","checkout-enabled":true,"required":true,"plans":[{"code":"ESSENTIAL","version":4,"amount":23333,"hosting-days":0},{"code":"PREMIUM","version":4,"amount":45555,"hosting-days":0},{"code":"ROYAL","version":4,"amount":55555,"hosting-days":90}]}}}'
$env:SPRING_PROFILES_ACTIVE = 'storage-production'
$env:SERVER_ADDRESS = '127.0.0.1'
$env:SERVER_PORT = "$port"
$env:MANAGEMENT_SERVER_PORT = "$management"
$env:INVITEMAGIC_ASSET_ROOT = (New-Item -ItemType Directory "$work/assets").FullName
$env:INVITEMAGIC_LEGACY_ROOT = (New-Item -ItemType Directory "$work/legacy").FullName
$env:INVITEMAGIC_LEGACY_ORIGINAL_ROOT = $env:INVITEMAGIC_LEGACY_ROOT
$env:APP_STORAGE_LOCATION = $env:INVITEMAGIC_LEGACY_ROOT
$env:CEREMONY_TEST_ORIGIN = "http://127.0.0.1:$port"
$env:CEREMONY_TEST_LOGIN = "$([guid]::NewGuid().ToString('N'))@example.test"
$env:CEREMONY_TEST_PASSWORD = "$([guid]::NewGuid().ToString('N'))Aa9!"
$key = New-Object byte[] 32
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($key)
$rng.Dispose()
$env:INVITEMAGIC_JWT_SECRET = [Convert]::ToBase64String($key)
$env:MAVEN_ARGS = '-o -B -ntp'
'APP_VIDEO_ENABLED','APP_VIDEO_FFMPEG','APP_VIDEO_FFPROBE' | ForEach-Object {
    [Environment]::SetEnvironmentVariable($_,$null,'Process')
}

function Start-Backend([string]$Mode) {
    if ($Mode -ne 'launcher') {
        $file = (Get-Command java.exe -CommandType Application).Source
        $jar = (Resolve-Path -LiteralPath "$root/target/invitemagic-0.0.1-SNAPSHOT.jar").Path
        $arguments = '-Dspring.datasource.password= -cp "' + $cp + '" com.invitemagic.billing.BillingFixture'
    } else {
        $file = (Get-Command powershell.exe).Source
        $arguments = "-NoProfile -File `"$root\scripts\dev\start-video.ps1`""
    }
    $script:backend = Start-Process -FilePath $file -ArgumentList $arguments -WorkingDirectory $root -WindowStyle Hidden -PassThru -RedirectStandardOutput "$work/$Mode.log" -RedirectStandardError "$work/$Mode.err"
    for ($try = 0; $try -lt 120; $try++) {
        $script:backend.Refresh()
        if ($script:backend.HasExited) { throw "$Mode frontend server exited before readiness" }
        $http = curl.exe -s --max-time 1 -o NUL -w '%{http_code}' "http://127.0.0.1:$management/actuator/health/readiness"
        if ($http -eq '200') { return }
        Start-Sleep -Milliseconds 500
    }
    throw "$Mode readiness timed out"
}

function Stop-Backend {
    if ($script:backend -and !$script:backend.HasExited) {
        # This is the newly spawned fixture process tree.
        taskkill.exe /PID $script:backend.Id /T /F | Out-Null
        $null = $script:backend.WaitForExit(5000)
    }
    $script:backend = $null
    for ($try = 0; $try -lt 30; $try++) {
        $ports = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
        if ($port -notin $ports -and $management -notin $ports) { return }
        Start-Sleep -Milliseconds 300
    }
    throw 'Fixture backend listener did not stop'
}

function Assert-Exit([string]$Action) {
    if ($LASTEXITCODE -ne 0) { throw "$Action failed with exit code $LASTEXITCODE" }
}

$db = $null
$bootstrapped = $false
$preserveFixture = $false
try {
    .\mvnw.cmd -o -B -ntp -DskipTests test-compile > "$drillArea/harness-compile.log"
    Assert-Exit 'Compile current migration and test harness'
    & $mysql --no-defaults --initialize-insecure "--datadir=$data" "--log-error=$work/mysql-init.log"
    Assert-Exit 'Disposable MySQL initialization'
    $db = Start-Process -FilePath $mysql -ArgumentList @('--no-defaults', "--datadir=`"$data`"", '--bind-address=127.0.0.1', "--port=$fixturePort", '--mysqlx=OFF', "--log-error=`"$work/mysql.log`"") -PassThru -WindowStyle Hidden
    for ($try = 0; $try -lt 100; $try++) {
        if ($db.HasExited) { throw 'Disposable MySQL exited' }
        if ($fixturePort -in [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port) { break }
        Start-Sleep -Milliseconds 300
    }
    java.exe '-Dspring.datasource.password=' -cp $cp com.invitemagic.database.BootstrapTestDatabase "$work/fixture-url.txt" > "$work/bootstrap.log"
    Assert-Exit 'Guarded fixture bootstrap'
    $bootstrapped = $true
    $env:INVITEMAGIC_JDBC_URL = (Get-Content "$work/fixture-url.txt" -Raw).Trim()
    $env:SPRING_DATASOURCE_URL = $env:INVITEMAGIC_JDBC_URL
    $env:APP_VIDEO_ENABLED='true'
    $env:APP_VIDEO_FFMPEG=(Get-Command ffmpeg.exe -CommandType Application | Select-Object -First 1).Source
    $env:APP_VIDEO_FFPROBE=(Get-Command ffprobe.exe -CommandType Application | Select-Object -First 1).Source
    $env:SPRING_PROFILES_ACTIVE='storage-production'
    if ($env:INVITEMAGIC_JDBC_URL -notmatch '^jdbc:mysql://127\.0\.0\.1:13384/(invite_task6_fixture_[0-9a-f]{32})\?serverTimezone=UTC$') { throw 'Expected a verified disposable fixture' }
    $dbSchema=$Matches[1]
    $mysqlClient='C:/Program Files/MySQL/MySQL Server 8.4/bin/mysql.exe'
    $mysqlOptions=@('--no-defaults','--host=127.0.0.1','--port=13384','--protocol=tcp','--user=root',("--database="+$dbSchema),'--batch','--raw','--skip-column-names')
    $identity=& $mysqlClient @mysqlOptions '--execute=SELECT @@datadir'
    if ($LASTEXITCODE -ne 0 -or (Resolve-Path -LiteralPath $identity).Path.TrimEnd([char[]]'\/') -ne (Resolve-Path -LiteralPath $data).Path.TrimEnd([char[]]'\/')) { throw 'Unexpected mysql fixture identity' }
    $seed=Get-Content -LiteralPath 'src/main/resources/db/reference/premium-template-collection.sql' -Raw
    & $mysqlClient @mysqlOptions "--execute=$seed"
    Assert-Exit 'Premium catalog reference install'
    $env:INVITEMAGIC_PUBLIC_ORIGIN = $env:CEREMONY_TEST_ORIGIN
    Start-Backend 'studio'
    if (!(Select-String -LiteralPath "$work/studio.log" -Pattern 'event=video_tools_ready' -Quiet)) { throw 'Missing readiness marker' }
    $env:E2E_BACKEND_URL=$env:CEREMONY_TEST_ORIGIN
    $env:E2E_BILLING_FAKE='true'
    node scripts/recovery/fixture/seed.mjs $work
    Assert-Exit 'Paid cross-feature verification'
    $state=Get-Content "$work/synthetic-state.json" -Raw | ConvertFrom-Json
    if($state.standardId -notmatch '^[1-9][0-9]*$'){throw 'Unexpected grandfather fixture ID'}
    $fixtureSql="UPDATE invitations SET billing_required=FALSE WHERE id=$($state.standardId) AND billing_project IS NULL; INSERT INTO billing_refund_observations(provider,payment_id,amount_refunded) SELECT provider,payment_id,250 FROM billing_attempts WHERE provider='FAKE_TEST';"
    & $mysqlClient @mysqlOptions "--execute=$fixtureSql"
    Assert-Exit 'Synthetic grandfathering and refund evidence'
} finally {
    try {
        if($script:backend){
            Stop-Backend
            Set-Content -LiteralPath "$work/writer-stopped.utc" -Value ([DateTimeOffset]::UtcNow.ToString('o'))
        }
    }
    finally {
        if($bootstrapped) { java.exe '-Dspring.datasource.password=' -cp $cp com.invitemagic.database.BootstrapTestDatabase --shutdown *> "$work/mysql-shutdown.log" }
        elseif($db -and !$db.HasExited) { Stop-Process -InputObject $db }
    }
}





