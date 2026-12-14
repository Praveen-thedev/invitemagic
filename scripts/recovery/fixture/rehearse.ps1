param([ValidatePattern('^[a-f0-9]{40}$')][string]$Revision)
if(!$Revision){
    $Revision=(& git rev-parse HEAD).Trim()
    if($LASTEXITCODE -or $Revision -notmatch '^[a-f0-9]{40}$'){throw 'A valid baseline revision is required'}
}
$ErrorActionPreference='Stop'
$root=(Resolve-Path .).Path
$area=(Resolve-Path target/restore-drill).Path
$source=(Get-Content "$area/latest-run.txt" -Raw).Trim()
if((Resolve-Path $source).Path -notlike "$area\demo-run-*"){throw 'Unexpected synthetic source directory'}
if(!(Test-Path "$source/synthetic-state.json")){throw 'The source fixture must complete before recovery'}
$run=(New-Item -ItemType Directory "$area/recovery-$([guid]::NewGuid().ToString('N'))").FullName
Set-Content "$area/latest-recovery.txt" -Value $run
$bin='C:/Program Files/MySQL/MySQL Server 8.4/bin'
$archive=(Resolve-Path target/invitemagic-0.0.1-SNAPSHOT.jar).Path
$sourcePort=13384
$targetPort=13385
$appPort=18198
$mgmtPort=18199
$used=[Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
foreach($port in $sourcePort,$targetPort,$appPort,$mgmtPort){if($port -in $used){throw 'Unexpected busy recovery port'}}
$sourceUrl=(Get-Content "$source/fixture-url.txt" -Raw).Trim()
if($sourceUrl -notmatch '^jdbc:mysql://127\.0\.0\.1:13384/(invite_task6_fixture_[a-f0-9]{32})\?serverTimezone=UTC$'){throw 'Unexpected source database identity'}
$sourceSchema=$Matches[1]
$sourceData=(Resolve-Path "$source/mysql").Path
$writerPattern=Select-String -LiteralPath "$source/studio.log" -Pattern 'with PID (\d+)'
if(!$writerPattern){throw 'Could not identify the stopped source writer'}
$writer=[int]$writerPattern[0].Matches[0].Groups[1].Value
$sourceDb=$null
$targetDb=$null
$app=$null
function JsonFile($Object,[string]$Path){
    [IO.File]::WriteAllText($Path,($Object|ConvertTo-Json -Depth 12),[Text.UTF8Encoding]::new($false))
}
function Wait-Db($Process,[int]$Port){
    for($i=0;$i -lt 60;$i++){
        if($Process.HasExited){throw 'Disposable server exited unexpectedly'}
        if($Port -in [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port){return}
        Start-Sleep -Milliseconds 300
    }
    throw 'Disposable server readiness timed out'
}
function Start-Db([int]$Port,[string]$Directory,[string]$Label,[string[]]$Extra=@()){
    $args=@('--no-defaults',("--datadir=$Directory"),'--bind-address=127.0.0.1',("--port=$Port"),
        '--mysqlx=OFF',("--log-error=$run/$Label.log"))+$Extra
    return Start-Process -FilePath "$bin/mysqld.exe" -ArgumentList $args -PassThru -WindowStyle Hidden
}
function Query([int]$Port,[string]$Sql,[string]$Schema=''){
    $args=@('--no-defaults','--protocol=tcp','--host=127.0.0.1',("--port=$Port"),'--user=root','--batch','--raw','--skip-column-names')
    if($Schema){$args+="--database=$Schema"}
    $result=& "$bin/mysql.exe" @args "--execute=$Sql"
    if($LASTEXITCODE){throw 'Disposable SQL failed'}
    return $result
}
function DbIdentity([int]$Port,[string]$Directory){
    $row=(Query $Port 'SELECT @@server_uuid,@@datadir').Split([char]9)
    if((Resolve-Path -LiteralPath $row[1]).Path.TrimEnd([char[]]'\/') -ne $Directory.TrimEnd([char[]]'\/')){
        throw 'Unexpected disposable database data directory'
    }
    return @{serverUuid=$row[0];dataDirectory=$Directory}
}
function Recovery([string]$Action,[string]$Config,[string]$Set=''){
    $args=@('scripts/recovery/recovery.mjs',$Action,$Config)
    if($Set){$args+=$Set}
    $out=& node.exe @args
    if($LASTEXITCODE){throw "$Action failed"}
    return ($out | ConvertFrom-Json)
}
function Expect-Failure([string]$Action,[string]$Config,[string]$Reason,[string]$Set=''){
    $args=@('scripts/recovery/recovery.mjs',$Action,$Config)
    if($Set){$args+=$Set}
    $prior=$ErrorActionPreference
    $ErrorActionPreference='Continue'
    try{
        $out=(& node.exe @args 2>&1 | Out-String)
        if($LASTEXITCODE -eq 0 -or $out -notmatch [regex]::Escape($Reason)){throw 'Expected validation rejection did not occur'}
    }finally{$ErrorActionPreference=$prior}
}
try{
    $sourceDb=Start-Db $sourcePort $sourceData 'source' @('--super-read-only=ON')
    Wait-Db $sourceDb $sourcePort
    $sourceIdentity=DbIdentity $sourcePort $sourceData
    $migrations=@(Query $sourcePort "SELECT CONCAT_WS(':',version,checksum) FROM flyway_schema_history WHERE success=1 AND type='SQL' ORDER BY installed_rank" $sourceSchema)
    $artifactDigest=(Get-FileHash -LiteralPath $archive).Hash.ToLowerInvariant()
    $backupDir=(New-Item -ItemType Directory "$run/sets").FullName
    $srcConfig=@{
        revision=$Revision;migrations=$migrations;artifact=$archive
        mysql="$bin/mysql.exe";mysqldump="$bin/mysqldump.exe";timeoutSeconds=90;maxBytes=536870912
        backupDirectory=$backupDir;writerPids=@($writer)
        roots=@{managed="$source/assets";legacy="$source/legacy"}
        database=($sourceIdentity + @{host='127.0.0.1';port=$sourcePort;schema=$sourceSchema})
    }
    JsonFile $srcConfig "$run/source-config.json"
    $running=@{}+$srcConfig
    $running.writerPids=@($PID)
    JsonFile $running "$run/running-writer.json"
    Expect-Failure 'backup-plan' "$run/running-writer.json" 'application writer is still running'
    Query $sourcePort 'SET GLOBAL super_read_only=OFF' | Out-Null
    try{Expect-Failure 'backup-plan' "$run/source-config.json" 'must be externally fenced'}
    finally{Query $sourcePort 'SET GLOBAL super_read_only=ON' | Out-Null}
    $state=Get-Content "$source/synthetic-state.json" -Raw | ConvertFrom-Json
    if($state.recoveredJobs){
        $counts=@(Query $sourcePort "SELECT CONCAT(status,':',COUNT(*)) FROM cinematic_render_jobs GROUP BY status ORDER BY status" $sourceSchema)
        if(('COMPLETED:1','QUEUED:1','RUNNING:1' | Where-Object { $_ -notin $counts })){throw 'Expected crashed and queued movie states in source'}
        "PASS checkpoint contains $($counts -join ', ')"
    }
    'PASS active writer and writable database rejected'
    $preflight=Recovery 'backup-plan' "$run/source-config.json"
    if($preflight.status -ne 'ready'){throw 'Backup preflight did not pass'}
    $backupTime=[Diagnostics.Stopwatch]::StartNew()
    $receipt=Recovery 'backup' "$run/source-config.json"
    $captureMs=$backupTime.ElapsedMilliseconds
    JsonFile $receipt "$run/backup-receipt.json"
    $set="$backupDir/$($receipt.id)"
    "PASS coordinated backup $captureMs ms including final verification and publication, $($receipt.bytes) bytes"
    Query $sourcePort 'SHUTDOWN' | Out-Null
    if(!$sourceDb.WaitForExit(15000)){throw 'Original DB did not shut down'}
    foreach($name in 'assets','legacy'){
        $current=(Resolve-Path -LiteralPath "$source/$name").Path
        if(!$current.StartsWith($source+'\',[StringComparison]::OrdinalIgnoreCase)){throw 'Unsafe storage root'}
        [IO.Directory]::Move($current,"$source/offline-$name")
        if(Test-Path "$source/$name"){throw 'Original storage remains accessible'}
    }
    'PASS original database listener and configured media roots are offline'

    $target=(New-Item -ItemType Directory "$run/disposable").FullName
    $data=(New-Item -ItemType Directory "$target/mysql").FullName
    $managed=(New-Item -ItemType Directory "$target/managed").FullName
    $legacy=(New-Item -ItemType Directory "$target/legacy").FullName
    & "$bin/mysqld.exe" --no-defaults --initialize-insecure "--datadir=$data" "--log-error=$run/init.log"
    if($LASTEXITCODE){throw 'Target initialization failed'}
    $targetDb=Start-Db $targetPort $data 'target'
    Wait-Db $targetDb $targetPort
    $identity=DbIdentity $targetPort $data
    if($identity.serverUuid -eq $sourceIdentity.serverUuid){throw 'Target must use an independent server UUID'}
    $targetSchema='invite_recovery_'+[guid]::NewGuid().ToString('N').Substring(0,16)
    JsonFile ($identity+@{kind='invitemagic-disposable-restore';port=$targetPort;schema=$targetSchema}) "$target/restore-target.json"
    $targetConfig=@{}+$srcConfig
    $targetConfig.disposableRoot=$target
    $targetConfig.roots=@{managed=$managed;legacy=$legacy}
    $targetConfig.manifestSha256=$receipt.manifestSha256
    $targetConfig.database=$identity+@{host='127.0.0.1';port=$targetPort;schema=$targetSchema}
    JsonFile $targetConfig "$run/target-config.json"
    $wrong=@{}+$targetConfig
    $wrong.database=@{}+$targetConfig.database
    $wrong.database.schema='invitemagic'
    JsonFile $wrong "$run/wrong-destination.json"
    Expect-Failure 'restore-plan' "$run/wrong-destination.json" 'high loopback fixture port' $set
    $review=Recovery 'verify' "$run/target-config.json" $set
    if($review.status -ne 'verified'){throw 'Bundle failed verification'}
    $planned=Recovery 'restore-plan' "$run/target-config.json" $set
    if($planned.status -ne 'ready'){throw 'Restore preflight did not pass'}
    $drill=[Diagnostics.Stopwatch]::StartNew()
    $restored=Recovery 'restore' "$run/target-config.json" $set
    JsonFile $restored "$run/restore-receipt.json"
    if($state.revokedRevision){
        if((Query $targetPort "SELECT CONCAT((SELECT COUNT(*) FROM billing_webhook_inbox WHERE provider='FAKE_TEST'), ':', (SELECT COUNT(*) FROM billing_refund_observations WHERE provider='FAKE_TEST' AND amount_refunded=250))" $targetSchema) -ne '1:1'){
            throw 'Synthetic signed inbox event or refund observation failed restoration'
        }
        'PASS signed inbox event and synthetic refund observation restored'
    }
    Expect-Failure 'restore-plan' "$run/target-config.json" 'already contains an application schema' $set
    'PASS wrong destination and repeated restore rejected'
    "PASS restored isolated MySQL and media $($restored.durationMs) ms checkpoint age $($restored.ageMs) ms"
    $url="jdbc:mysql://127.0.0.1:$targetPort/$targetSchema" + '?serverTimezone=UTC'
    $cp='target/classes;'+(Get-Content target/release-classpath.txt -Raw).Trim()
    java.exe -cp $cp scripts/recovery/fixture/validate-restored.java $url
    if($LASTEXITCODE){throw 'Restored Flyway validation failed'}
    $env:SPRING_APPLICATION_JSON='{"spring":{"datasource":{"password":""}},"app":{"billing":{"mode":"DISABLED","checkout-enabled":false,"required":true,"plans":[{"code":"ESSENTIAL","version":4,"amount":23333,"hosting-days":0},{"code":"PREMIUM","version":4,"amount":45555,"hosting-days":0},{"code":"ROYAL","version":4,"amount":55555,"hosting-days":90}]}}}'
    $env:SPRING_PROFILES_ACTIVE='storage-production'
    $env:SPRING_DATASOURCE_USERNAME='root'
    $env:SPRING_DATASOURCE_URL=$url
    $env:INVITEMAGIC_JDBC_URL=$url
    $env:SERVER_ADDRESS='127.0.0.1'
    $env:SERVER_PORT="$appPort"
    $env:MANAGEMENT_SERVER_PORT="$mgmtPort"
    $env:INVITEMAGIC_ASSET_ROOT=$managed
    $env:INVITEMAGIC_LEGACY_ROOT=$legacy
    $env:INVITEMAGIC_LEGACY_ORIGINAL_ROOT="$source/legacy"
    $env:APP_STORAGE_LOCATION=$legacy
    $env:INVITEMAGIC_PUBLIC_ORIGIN="http://127.0.0.1:$appPort"
    $secret=New-Object byte[] 32
    $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
    try{$rng.GetBytes($secret)}finally{$rng.Dispose()}
    $env:INVITEMAGIC_JWT_SECRET=[Convert]::ToBase64String($secret)
    $env:APP_VIDEO_ENABLED='true'
    $env:APP_VIDEO_FFMPEG=(Get-Command ffmpeg.exe).Source
    $env:APP_VIDEO_FFPROBE=(Get-Command ffprobe.exe).Source
    'APP_BILLING_KEY_ID','APP_BILLING_KEY_SECRET','APP_BILLING_WEBHOOK_SECRET','APP_BILLING_PREVIOUS_WEBHOOK_SECRET' | ForEach-Object {
        [Environment]::SetEnvironmentVariable($_,$null,'Process')
    }
    $app=Start-Process -FilePath (Get-Command java.exe).Source -ArgumentList @('-jar',('"'+$archive+'"')) -WorkingDirectory $root -PassThru -WindowStyle Hidden -RedirectStandardOutput "$run/app.log" -RedirectStandardError "$run/app-error.log"
    $ready=$false
    for($i=0;$i -lt 120;$i++){
        if($app.HasExited){throw 'Restored app exited before readiness'}
        if((curl.exe -s --max-time 1 -o NUL -w '%{http_code}' "http://127.0.0.1:$mgmtPort/actuator/health/readiness") -eq '200'){$ready=$true;break}
        Start-Sleep -Milliseconds 500
    }
    if(!$ready){throw 'Restored app readiness timed out'}
    $readyMs=$drill.ElapsedMilliseconds
    $writerStopMarker="$source/writer-stopped.utc"
    $syntheticPauseMs=$null
    if(Test-Path -LiteralPath $writerStopMarker){
        $writerStopped=[DateTimeOffset]::Parse((Get-Content -LiteralPath $writerStopMarker -Raw).Trim())
        $syntheticPauseMs=[Math]::Round(([DateTimeOffset]::UtcNow-$writerStopped).TotalMilliseconds)
    }
    node.exe scripts/recovery/fixture/verify-restored.mjs $source $run
    if($LASTEXITCODE){throw 'Restored app verification failed'}
    foreach($name in 'royal.png','royal.mp4'){
        & (Get-Command ffmpeg.exe).Source -v error -xerror -i "$run/$name" -map 0 -f null NUL
        if($LASTEXITCODE){throw 'Restored media decoding failed'}
    }
    $media=& (Get-Command ffprobe.exe).Source -v error -show_entries 'stream=codec_name,width,height:format=duration' -of json "$run/royal.mp4" | ConvertFrom-Json
    if($LASTEXITCODE -or $media.streams[0].codec_name -ne 'h264' -or $media.streams[0].width -ne 1080 -or $media.streams[0].height -ne 1920){throw 'Restored video probe failed'}
    "PASS restored MP4 H.264 1080x1920 duration=$($media.format.duration)"
    java.exe '-Djava.awt.headless=true' -cp $cp scripts/recovery/fixture/ReadSamplePdfs.java "$run/royal.pdf"
    if($LASTEXITCODE){throw 'Restored PDF rasterization failed'}
    $verifiedMs=$drill.ElapsedMilliseconds
    "PASS application ready and validated in $verifiedMs ms from start of restore"

    # Switch from the checkout-disabled packaged app to the synthetic in-memory payment gateway.
    taskkill.exe /PID $app.Id /T /F | Out-Null
    if($LASTEXITCODE -or !$app.WaitForExit(10000)){throw 'Unable to stop the restored application'}
    $fixtureClasses=(New-Item -ItemType Directory "$run/fixture-classes").FullName
    $fixtureCp="target/test-classes;$cp"
    javac.exe -cp $fixtureCp -d $fixtureClasses scripts/recovery/fixture/ReconcileRestoredPayment.java
    if($LASTEXITCODE){throw 'Could not compile the restored payment fixture'}
    $paymentArgs=@('-Dspring.devtools.restart.enabled=false','-cp',('"'+"$fixtureClasses;$fixtureCp"+'"'),
        'com.invitemagic.billing.ReconcileRestoredPayment',$identity.serverUuid,('"'+$target+'"'),$state.pending.id)
    $payment=Start-Process -FilePath (Get-Command java.exe).Source -ArgumentList $paymentArgs -WorkingDirectory $root -PassThru -WindowStyle Hidden `
        -RedirectStandardOutput "$run/payment-reconciliation.log" -RedirectStandardError "$run/payment-reconciliation-error.log"
    # Windows PowerShell must retain the process handle to report the exit code after redirected execution.
    $null=$payment.Handle
    if(!$payment.WaitForExit(120000)){Stop-Process -InputObject $payment;throw 'Restored payment reconciliation timed out'}
    if($payment.ExitCode -ne 0 -or !(Select-String -Quiet -LiteralPath "$run/payment-reconciliation.log" -Pattern '^PASS restored pending payment')){
        throw 'Restored payment reconciliation failed. See the payment reconciliation logs'
    }
    Select-String -LiteralPath "$run/payment-reconciliation.log" -Pattern '^PASS restored pending payment' | ForEach-Object Line
    JsonFile @{status='passed';captureMs=$captureMs;readyMs=$readyMs;verifiedMs=$verifiedMs;reconciledMs=$drill.ElapsedMilliseconds;
        syntheticPauseMs=$syntheticPauseMs;artifactSha256=$artifactDigest} "$run/timing.json"
}finally{
    if($app -and !$app.HasExited){taskkill.exe /PID $app.Id /T /F | Out-Null}
    if($targetDb -and !$targetDb.HasExited){
        try{DbIdentity $targetPort $data | Out-Null;Query $targetPort 'SHUTDOWN' | Out-Null}
        finally{if(!$targetDb.WaitForExit(15000)){Stop-Process -InputObject $targetDb}}
    }
    if($sourceDb -and !$sourceDb.HasExited){
        try{DbIdentity $sourcePort $sourceData | Out-Null;Query $sourcePort 'SHUTDOWN' | Out-Null}
        finally{if(!$sourceDb.WaitForExit(15000)){Stop-Process -InputObject $sourceDb}}
    }
}

