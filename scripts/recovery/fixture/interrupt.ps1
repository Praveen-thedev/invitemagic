param([string]$MySqlBin='C:/Program Files/MySQL/MySQL Server 8.4/bin')
$ErrorActionPreference='Stop'
$root=(Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
Set-Location -LiteralPath $root
$area=(Resolve-Path 'target/restore-drill').Path
$prior=(Get-Content "$area/latest-recovery.txt" -Raw).Trim()
if((Resolve-Path -LiteralPath $prior).Path -notlike "$area\recovery-*"){throw 'Expected a disposable recovery fixture'}
$old=Get-Content -LiteralPath "$prior/target-config.json" -Raw | ConvertFrom-Json
$receipt=Get-Content -LiteralPath "$prior/backup-receipt.json" -Raw | ConvertFrom-Json
if($receipt.id -notmatch '^[a-f0-9-]{36}$'){throw 'Invalid prior checkpoint identity'}
$set=(Resolve-Path -LiteralPath "$prior/sets/$($receipt.id)").Path
$run=(New-Item -ItemType Directory "$area/interruption-$([guid]::NewGuid().ToString('N'))").FullName
Set-Content -LiteralPath "$area/latest-interruption.txt" -Value $run
$node=(Get-Command node.exe).Source
$mysql=(Resolve-Path -LiteralPath "$MySqlBin/mysql.exe").Path
$mysqladmin=(Resolve-Path -LiteralPath "$MySqlBin/mysqladmin.exe").Path
$mysqld=(Resolve-Path -LiteralPath "$MySqlBin/mysqld.exe").Path
$ports=13387,13388,13389
$listening=[Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
if($ports | Where-Object {$_ -in $listening}){throw 'An interruption fixture port is occupied'}
$servers=@()
$active=$null
$utf8=[Text.UTF8Encoding]::new($false)

function Save-Json($Value,[string]$Path){
    [IO.File]::WriteAllText($Path,($Value|ConvertTo-Json -Depth 12),$utf8)
}

function Sql($Server,[string]$Statement){
    $args=@('--no-defaults','--protocol=tcp','--host=127.0.0.1',("--port="+$Server.Port),
        '--user=root','--batch','--raw','--skip-column-names')
    $out=& $mysql @args "--execute=$Statement"
    if($LASTEXITCODE){throw 'Disposable interruption SQL failed'}
    $out
}

function New-Server([int]$Port,[string]$Label){
    $workspace=(New-Item -ItemType Directory "$run/$Label").FullName
    $data=(New-Item -ItemType Directory "$workspace/mysql").FullName
    $managed=(New-Item -ItemType Directory "$workspace/managed").FullName
    $legacy=(New-Item -ItemType Directory "$workspace/legacy").FullName
    & $mysqld --no-defaults --initialize-insecure "--datadir=$data" "--log-error=$workspace/init.log"
    if($LASTEXITCODE){throw 'Fixture initialization failed'}
    $db=Start-Process -FilePath $mysqld -ArgumentList @('--no-defaults',("--datadir="+$data),
        '--bind-address=127.0.0.1',"--port=$Port",'--mysqlx=OFF',("--log-error=$workspace/mysql.log")) -PassThru -WindowStyle Hidden
    $server=[pscustomobject]@{Process=$db;Port=$Port;Data=$data;Workspace=$workspace;Managed=$managed;Legacy=$legacy;Config="$workspace/restore.json"}
    $script:servers+=@($server)
    for($i=0;$i -lt 100;$i++){
        if($db.HasExited){throw 'Disposable interruption server exited'}
        if($Port -in [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port){break}
        Start-Sleep -Milliseconds 200
    }
    $identity=(Sql $server 'SELECT @@server_uuid,@@datadir').Split([char]9)
    if((Resolve-Path -LiteralPath $identity[1]).Path.TrimEnd([char[]]'\/') -ne $data){throw 'Unexpected data-directory identity'}
    $schema='invite_recovery_'+[guid]::NewGuid().ToString('N').Substring(0,16)
    $target=@{host='127.0.0.1';port=$Port;serverUuid=$identity[0];dataDirectory=$data;schema=$schema}
    Save-Json ($target+@{kind='invitemagic-disposable-restore'}) "$workspace/restore-target.json"
    $server | Add-Member -NotePropertyName Database -NotePropertyValue $target
    $server
}

function Restore-Config($Server,[string]$ManifestHash){
    Save-Json @{
        revision=$old.revision;artifact=$old.artifact;migrations=$old.migrations;mysql=$mysql
        disposableRoot=$Server.Workspace;manifestSha256=$ManifestHash
        maxBytes=536870912;timeoutSeconds=90;roots=@{managed=$Server.Managed;legacy=$Server.Legacy}
        database=$Server.Database
    } $Server.Config
}

function Invoke-Recovery([string]$Action,[string]$Config,[string]$Bundle=''){
    $args=@('scripts/recovery/recovery.mjs',$Action,$Config)
    if($Bundle){$args+=$Bundle}
    $out=& $node @args
    if($LASTEXITCODE){throw "$Action failed"}
    $out | ConvertFrom-Json
}

function Expect-Denial([string]$Action,[string]$Config,[string]$Pattern,[string]$Bundle=''){
    $args=@('scripts/recovery/recovery.mjs',$Action,$Config)
    if($Bundle){$args+=$Bundle}
    $saved=$ErrorActionPreference
    $ErrorActionPreference='Continue'
    try{
        $out=(& $node @args 2>&1 | Out-String)
        if($LASTEXITCODE -eq 0 -or $out -notmatch $Pattern){throw 'Expected safety rejection did not occur'}
    }finally{$ErrorActionPreference=$saved}
}

function Start-Recovery([string]$Action,[string]$Config,[string]$Label,[string]$Bundle=''){
    $args=@('scripts/recovery/recovery.mjs',$Action,('"'+$Config+'"'))
    if($Bundle){$args+=('"'+$Bundle+'"')}
    $logs=@{RedirectStandardOutput="$run/$Label.out";RedirectStandardError="$run/$Label.err"}
    Start-Process -FilePath $node -ArgumentList $args -WorkingDirectory $root -PassThru -WindowStyle Hidden @logs
}

function Stop-Tree($Process){
    if(!$Process.HasExited){
        & taskkill.exe /PID $Process.Id /T /F | Out-Null
        if($LASTEXITCODE -or !$Process.WaitForExit(10000)){throw 'Fixture process did not stop'}
    }
}

function Wait-Observed($Process,[scriptblock]$Condition){
    $deadline=[DateTime]::UtcNow.AddSeconds(30)
    while([DateTime]::UtcNow -lt $deadline){
        if(& $Condition){return}
        if($Process.HasExited){throw 'Fixture process completed or failed before the interruption condition'}
        Start-Sleep -Milliseconds 5
    }
    throw 'Fixture did not reach the intended interruption condition'
}

try{
    $source=New-Server $ports[0] 'source'
    Restore-Config $source $receipt.manifestSha256
    $first=Invoke-Recovery 'restore' $source.Config $set
    if($first.status -ne 'restored'){throw 'Could not initialize the synthetic source'}
    # Fixture-only data widens the media transfer window. It belongs to no application record.
    $padding=Join-Path $source.Managed '000-synthetic-interruption-padding.bin'
    $stream=[IO.File]::Open($padding,[IO.FileMode]::CreateNew)
    try{$stream.SetLength(96MB)}finally{$stream.Dispose()}
    $writer=Start-Process -FilePath (Get-Command cmd.exe).Source -ArgumentList @('/d','/c','exit','0') -PassThru -WindowStyle Hidden
    if(!$writer.WaitForExit(8000)){throw 'Synthetic writer did not stop'}
    Sql $source 'SET GLOBAL super_read_only=ON' | Out-Null
    $sets=(New-Item -ItemType Directory "$run/sets").FullName
    $sourceConfig=@{
        revision=$old.revision;artifact=$old.artifact;migrations=$old.migrations;mysql=$mysql
        mysqldump=(Resolve-Path "$MySqlBin/mysqldump.exe").Path
        backupDirectory=$sets;maxBytes=536870912;timeoutSeconds=90;writerPids=@($writer.Id)
        roots=@{managed=$source.Managed;legacy=$source.Legacy};database=$source.Database
    }
    $sourceConfigPath="$run/source.json"
    Save-Json $sourceConfig $sourceConfigPath
    $invalid=@{}+$sourceConfig
    $invalid.maxBytes=[int64](Get-Item -LiteralPath $sets).PSDrive.Free+1
    Save-Json $invalid "$run/no-capacity.json"
    Expect-Denial 'backup-plan' "$run/no-capacity.json" 'Insufficient free space'
    'PASS actual backup disk-availability preflight rejected'

    $active=Start-Recovery 'backup' $sourceConfigPath 'capture-killed'
    Wait-Observed $active { @(Get-ChildItem -LiteralPath $sets -Directory -Filter '*.incomplete').Count -eq 1 }
    Stop-Tree $active
    $active=$null
    if(!(Test-Path -LiteralPath "$sets/.backup.lock") -or @(Get-ChildItem -LiteralPath $sets -Directory | Where-Object Name -notlike '*.incomplete').Count){
        throw 'Interrupted capture was not kept private'
    }
    Expect-Denial 'backup-plan' $sourceConfigPath 'locked by a running or interrupted capture'
    'PASS interrupted backup remained incomplete and blocked overlapping capture'
    # Preserve the partial set. Release only the stale lock of the terminated fixture.
    Remove-Item -LiteralPath "$sets/.backup.lock"
    $complete=Invoke-Recovery 'backup' $sourceConfigPath
    $bundle=Join-Path $sets $complete.id
    if($complete.status -ne 'complete'){throw 'Backup retry did not complete'}
    'PASS capture retry published a complete set'

    $broken=New-Server $ports[1] 'interrupted'
    Restore-Config $broken $complete.manifestSha256
    $active=Start-Recovery 'restore' $broken.Config 'restore-killed' $bundle
    $partial=Join-Path $broken.Managed '000-synthetic-interruption-padding.bin'
    Wait-Observed $active { Test-Path -LiteralPath $partial }
    Stop-Tree $active
    $active=$null
    if(!(Test-Path -LiteralPath "$($broken.Workspace)/.restore.incomplete") -or
        (Test-Path -LiteralPath "$($broken.Workspace)/.restore.complete")){
        throw 'Interrupted restore was marked as complete'
    }
    Expect-Denial 'restore-plan' $broken.Config 'already contains an application schema|contains an interrupted import marker' $bundle
    'PASS interrupted media restore left an incomplete marker and target reuse was rejected'

    $fresh=New-Server $ports[2] 'retry'
    Restore-Config $fresh $complete.manifestSha256
    $final=Invoke-Recovery 'restore' $fresh.Config $bundle
    if($final.status -ne 'restored' -or !(Test-Path -LiteralPath "$($fresh.Workspace)/.restore.complete")){
        throw 'Restore to a new target did not complete'
    }
    "PASS independent restore retry completed in $($final.durationMs) ms"
}finally{
    if($active){Stop-Tree $active}
    foreach($server in $servers){
        if(!$server.Process.HasExited){
            try{
                $actual=Sql $server 'SELECT @@datadir'
                if((Resolve-Path -LiteralPath $actual).Path.TrimEnd([char[]]'\/') -ne $server.Data){throw 'Unexpected shutdown target'}
                & $mysqladmin --no-defaults --protocol=tcp --host=127.0.0.1 ("--port="+$server.Port) --user=root shutdown
            }finally{
                if(!$server.Process.WaitForExit(8000)){Stop-Process -InputObject $server.Process}
            }
        }
    }
}
