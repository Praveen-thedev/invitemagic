param([string]$MySqlServer = 'C:/Program Files/MySQL/MySQL Server 8.4/bin/mysqld.exe',
      [int]$MySqlPort = 13348)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $root
$database = $null
$application = $null
$bootstrapped = $false
try {
    $listeners = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
    if ($MySqlPort -lt 1024 -or $MySqlPort -eq 3306 -or
        $MySqlPort -eq 18105 -or $MySqlPort -in $listeners -or 18105 -in $listeners) {
        throw 'Select free disposable ports'
    }
    $run = (New-Item -ItemType Directory -Force "target/billing-browser-$([guid]::NewGuid().ToString('N'))").FullName
    $data = (New-Item -ItemType Directory "$run/mysql").FullName
    $temp = (New-Item -ItemType Directory "$run/tmp").FullName
    $env:INVITEMAGIC_TEST_MYSQL_DATADIR = $data
    $env:INVITEMAGIC_TEST_MYSQL_PORT = "$MySqlPort"
    $env:SPRING_DATASOURCE_USERNAME = 'root'
    $env:SPRING_PROFILES_ACTIVE = ''
    & $MySqlServer --no-defaults --initialize-insecure "--datadir=$data" "--log-error=$run/mysql-init.log"
    if ($LASTEXITCODE -ne 0) { throw 'MySQL fixture initialization failed' }
    $database = Start-Process -FilePath $MySqlServer -ArgumentList @('--no-defaults',"--datadir=`"$data`"",
        '--bind-address=127.0.0.1',"--port=$MySqlPort",'--mysqlx=OFF',"--log-error=`"$run/mysql.log`"") -PassThru -WindowStyle Hidden
    npm.cmd --prefix frontend run build:backend
    if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed' }
    .\mvnw.cmd -B -ntp -o -DskipTests test-compile dependency:build-classpath "-Dmdep.outputFile=$run/classpath.txt"
    if ($LASTEXITCODE -ne 0) { throw 'Fixture build failed' }
    $cp = 'target/test-classes;target/classes;' + (Get-Content "$run/classpath.txt" -Raw).Trim()
    java.exe '-Dspring.datasource.password=' --class-path $cp com.invitemagic.database.BootstrapTestDatabase "$run/url.txt"
    if ($LASTEXITCODE -ne 0) { throw 'Guarded schema bootstrap failed' }
    $bootstrapped = $true
    $env:SPRING_DATASOURCE_URL = (Get-Content "$run/url.txt" -Raw).Trim()
    $application = Start-Process -FilePath (Get-Command java.exe).Source -ArgumentList @('-Dspring.datasource.password=',
        '-Dspring.devtools.restart.enabled=false',
        "`"-Djava.io.tmpdir=$temp`"",'-Djava.awt.headless=true','--class-path',"`"$cp`"",
        'com.invitemagic.billing.BillingBrowserFixture') -WindowStyle Hidden -PassThru -RedirectStandardOutput "$run/app.log" -RedirectStandardError "$run/app.err"
    $ready = $false
    for ($attempt=0; $attempt -lt 80; $attempt++) {
        if ($application.HasExited) { throw "Billing fixture exited. See $run/app.log" }
        if ((curl.exe -s -o NUL -w '%{http_code}' 'http://127.0.0.1:18105/api/v1/packages') -eq '200') {
            $ready = $true
            break
        }
        Start-Sleep -Milliseconds 500
    }
    if (!$ready) { throw "Billing fixture did not become ready. See $run/app.log" }
    $env:E2E_BACKEND_URL = 'http://127.0.0.1:18105'
    $env:E2E_BILLING_FAKE = 'true'
    Push-Location frontend
    try {
        npm.cmd exec -- playwright test --config playwright.production.config.ts "--output=$run/browser" billing.spec.ts
        if ($LASTEXITCODE -ne 0) { throw "Billing browser test failed. See $run" }
    } finally { Pop-Location }
    Write-Output "Synthetic browser evidence in $run"
} finally {
    if ($application -and !$application.HasExited) { Stop-Process -InputObject $application }
    if ($bootstrapped) {
        java.exe '-Dspring.datasource.password=' --class-path $cp com.invitemagic.database.BootstrapTestDatabase --shutdown
    } elseif ($database -and !$database.HasExited) {
        Stop-Process -InputObject $database
    }
    Pop-Location
}
