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
    $classPath = Join-Path $root 'build\install\robocup\lib\*'
    if (!$env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME = Join-Path $root '.gradle-user-home' }
    $env:JAVA_HOME = Split-Path (Split-Path $javac)
    New-Item -ItemType Directory -Force -Path $logs | Out-Null
    New-Item -ItemType Directory -Path $lock -ErrorAction Stop | Out-Null
    $ownsLock = $true
    Write-Host 'Building Java and Jason dependencies (first run requires Internet access)...'
    $ErrorActionPreference = 'Continue'
    & (Join-Path $root 'gradlew.bat') -p $root --console=plain installDist > (Join-Path $logs 'build.log') 2>&1
    $buildExit = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($buildExit -ne 0) { throw 'Build failed. See logs/build.log. JDK 21 and Internet access are required.' }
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
            $arguments = '"-Drobocup.root={0}" -cp "{1}" Krislet -host 127.0.0.1 -team {2} -goalie {3}' -f $root, $classPath, $team, ($number -eq 1).ToString().ToLowerInvariant()
            $player = Start-Process -FilePath $java -ArgumentList $arguments -WorkingDirectory (Join-Path $root 'Demo\Krislet') -RedirectStandardOutput (Join-Path $logs "$team-$number.log") -RedirectStandardError (Join-Path $logs "$team-$number-error.log") -PassThru
            $processes.Add($player)
            Start-Sleep -Milliseconds 500
        }
    }
    Write-Host 'Started two Jason/AgentSpeak teams with 5 players per team.'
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
