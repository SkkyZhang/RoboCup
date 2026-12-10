#!/bin/bash
set -eo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
export WINEPREFIX="$ROOT/wine-prefix"
export WINEDEBUG=-all
export WINEDLLOVERRIDES='mscoree,mshtml='
WINE="$ROOT/Wine Stable.app/Contents/Resources/wine/bin/wine"
WINESERVER="$ROOT/Wine Stable.app/Contents/Resources/wine/bin/wineserver"
fail() { echo "$1"; read -r -p 'Press Enter to exit. ' _; exit 1; }
[ -x "$WINE" ] || fail 'Wine is missing. See README.txt for setup instructions.'
export JAVA_HOME="$(/usr/libexec/java_home -v 21 2>/dev/null)" || fail 'JDK 21 is required. Install a JDK, then try again.'
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$ROOT/.gradle-user-home}"
mkdir -p "$ROOT/logs"
if ! mkdir "$ROOT/.running" 2>/dev/null; then
  fail 'RoboCup is already running. Close the existing launcher. See README.txt if a previous run crashed.'
fi
PIDS=()
cleanup() {
  trap - EXIT INT TERM
  for pid in "${PIDS[@]}"; do kill "$pid" 2>/dev/null || true; done
  "$WINESERVER" -k 2>/dev/null || true
  rmdir "$ROOT/.running" 2>/dev/null || true
}
trap cleanup EXIT
trap 'exit 0' INT TERM
echo 'Building Java and Jason dependencies (first run requires Internet access)...'
if ! "$ROOT/gradlew" -p "$ROOT" --console=plain installDist >"$ROOT/logs/build.log" 2>&1; then
  cat "$ROOT/logs/build.log"
  fail 'Build failed. Check logs/build.log.'
fi
echo 'Starting RoboCup. First-time Wine setup may take a minute...'
if ! "$WINE" wineboot -u >"$ROOT/logs/wineboot.log" 2>&1; then
  cat "$ROOT/logs/wineboot.log"
  fail 'Wine initialization failed. Check logs/wineboot.log.'
fi
"$WINESERVER" -w
cd "$ROOT/Demo/rcssserver-14.0.3-win"
"$WINE" ./rcssserver.exe >"$ROOT/logs/server.log" 2>&1 &
PIDS+=("$!")
sleep 3
if ! kill -0 "${PIDS[0]}" 2>/dev/null; then
  cat "$ROOT/logs/server.log"
  fail 'The server failed to start. Check whether UDP port 6000 is already in use.'
fi
cd "$ROOT/Demo/rcssmonitor-14.1.0-win"
"$WINE" ./rcssmonitor.exe >"$ROOT/logs/monitor.log" 2>&1 &
PIDS+=("$!")
for team in Carleton University; do
  for number in 1 2 3 4 5; do
    "$JAVA_HOME/bin/java" "-Drobocup.root=$ROOT" -cp "$ROOT/build/install/robocup/lib/*" Krislet -host 127.0.0.1 -team "$team" -goalie "$([ "$number" = 1 ] && echo true || echo false)" >"$ROOT/logs/$team-$number.log" 2>&1 &
    PIDS+=("$!")
    sleep 0.5
  done
done
echo 'Started two Jason/AgentSpeak teams with 5 players per team.'
echo 'Use the referee menu in the field window to select Kick Off.'
echo 'Press Enter here (or Control+C) to stop all RoboCup components.'
read -r _
