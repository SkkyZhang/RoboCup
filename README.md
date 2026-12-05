# RoboCup Demo

A shared Java soccer-agent project with launchers for macOS and Windows.

## Quick start

Install **JDK 21** on either platform.

- **macOS:** Place `Wine Stable.app` beside the launcher, install Rosetta 2 on Apple Silicon, and double-click `Start-RoboCup-Mac.command`.
- **Windows:** Set `JAVA_HOME` to your JDK directory (or add its `bin` folder to `PATH`), then double-click `Start-RoboCup-Windows.bat`. Wine is not needed.

The launcher compiles `Demo/Krislet/*.java` and starts the simulation server, monitor, and two teams of five players. Select **Kick Off** in the monitor's referee menu. Press Enter in the launcher window to stop the components.

Wine is a local dependency and is not included in this repository. Download the [Wine 11.0 macOS package](https://github.com/Gcenx/macOS_Wine_builds/releases/tag/11.0_1), extract it, and place the application bundle at the project root.

## Team development

1. Clone this repository.
2. Create a feature branch: `git switch -c your-feature`.
3. Edit Java sources under `Demo/Krislet`.
4. Run the platform launcher and check `logs` for errors.
5. Commit source changes, push the branch, and open a pull request.

Both launchers compile the same Java source into `build/classes`. Keep generated classes, logs, Wine binaries, and Wine prefixes out of Git. The included `.gitignore` covers these local files.

## Project layout

| Path | Purpose |
| --- | --- |
| `Demo/Krislet` | Shared Java agent source |
| `Demo/rcssserver-14.0.3-win` | Windows server, dependencies, and settings |
| `Demo/rcssmonitor-14.1.0-win` | Windows monitor, dependencies, and settings |
| `Start-RoboCup-Mac.command` | macOS launcher using Wine |
| `Start-RoboCup-Windows.bat` | Windows entry point |
| `Start-RoboCup-Windows.ps1` | Windows startup and process cleanup |
| `README.txt` | Detailed setup and troubleshooting |

## Upstream software

This repository includes legacy RoboCup server/monitor binaries and dependencies. Their original license notices and attribution remain in the corresponding `Demo` subdirectories. No new blanket license is applied to those components.

## Validation status

The Java sources compile with JDK 21 and the Mac launcher passes Bash syntax validation. Full desktop behavior should be checked on each target operating system; the Windows launcher has not yet been tested on Windows.
