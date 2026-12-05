$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$processes = New-Object 'System.Collections.Generic.List[System.Diagnostics.Process]'
$lock = Join-Path $root '.running'
$ownsLock = $false
try {
    $java = $null
    $javac = $null
    if ($env:JAVA_HOME) {
        $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
        $javac = Join-Path $env:JAVA_HOME 'bin\javac.exe'
    }
    if (!$java -or !(Test-Path $java) -or !(Test-Path $javac)) {
        $java = (Get-Command java.exe -ErrorAction Stop).Source
        $javac = (Get-Command javac.exe -ErrorAction Stop).Source
    }
    $logs = Join-Path $root 'logs'
    $classes = Join-Path $root 'build\classes'
    New-Item -ItemType Directory -Force -Path $logs, $classes | Out-Null
    New-Item -ItemType Directory -Path $lock -ErrorAction Stop | Out-Null
    $ownsLock = $true
    Write-Host 'Compiling shared Java sources (JDK 21 recommended)...'
    $sources = @(Get-ChildItem (Join-Path $root 'Demo\Krislet\*.java') | ForEach-Object { $_.FullName })
    # Windows PowerShell treats native stderr as an error record. Check javac's exit code explicitly.
    $ErrorActionPreference = 'Continue'
    & $javac -d $classes @sources > (Join-Path $logs 'compile.log') 2>&1
    $compileExit = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($compileExit -ne 0) { throw 'Compilation failed. See logs/compile.log.' }
    $serverDir = Join-Path $root 'Demo\rcssserver-14.0.3-win'
    $monitorDir = Join-Path $root 'Demo\rcssmonitor-14.1.0-win'
    Write-Host 'Starting the Windows server and monitor...'
    $server = Start-Process -FilePath (Join-Path $serverDir 'rcssserver.exe') -WorkingDirectory $serverDir -RedirectStandardOutput (Join-Path $logs 'server.log') -RedirectStandardError (Join-Path $logs 'server-error.log') -PassThru
    $processes.Add($server)
    Start-Sleep -Seconds 3
    if ($server.HasExited) { throw 'The server failed to start. Check logs/server-error.log and UDP port 6000.' }
    $monitor = Start-Process -FilePath (Join-Path $monitorDir 'rcssmonitor.exe') -WorkingDirectory $monitorDir -RedirectStandardOutput (Join-Path $logs 'monitor.log') -RedirectStandardError (Join-Path $logs 'monitor-error.log') -PassThru
    $processes.Add($monitor)
    foreach ($team in @('Carleton', 'University')) {
        foreach ($number in 1..5) {
            $arguments = '-cp "{0}" Krislet -host 127.0.0.1 -team {1}' -f $classes, $team
            $player = Start-Process -FilePath $java -ArgumentList $arguments -WorkingDirectory (Join-Path $root 'Demo\Krislet') -RedirectStandardOutput (Join-Path $logs "$team-$number.log") -RedirectStandardError (Join-Path $logs "$team-$number-error.log") -PassThru
            $processes.Add($player)
            Start-Sleep -Milliseconds 500
        }
    }
    Write-Host 'Started Carleton and University with 5 players per team.'
    Write-Host 'Use the referee menu in the field window to select Kick Off.'
    [void](Read-Host 'Press Enter here to stop all RoboCup components')
} catch {
    Write-Host ("Startup failed: " + $_.Exception.Message) -ForegroundColor Red
    Write-Host 'Install JDK 21 and set JAVA_HOME or add its bin folder to PATH.'
    Write-Host 'If .running already exists, close the other launcher. See README.txt for crash recovery.'
    [void](Read-Host 'Press Enter to exit')
    exit 1
} finally {
    foreach ($process in $processes) {
        if (!$process.HasExited) { Stop-Process -Id $process.Id -ErrorAction SilentlyContinue }
    }
    if ($ownsLock) { Remove-Item -LiteralPath $lock -ErrorAction SilentlyContinue }
}
