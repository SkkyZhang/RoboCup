# RoboCup with Jason BDI

A cross-platform RoboCup team using **Jason 3.3.0** and **AgentSpeak** for player decisions. Java retains the existing UDP protocol and visual parser.

## Quick start

Install **JDK 21**. The checked-in Gradle wrapper downloads Gradle and Jason dependencies on the first build, so Internet access is required initially.

- **macOS:** Place `Wine Stable.app` beside the launcher, install Rosetta 2 on Apple Silicon, and double-click `Start-RoboCup-Mac.command`.
- **Windows:** Set `JAVA_HOME` to JDK 21 (or add the JDK `bin` folder to `PATH`), then double-click `Start-RoboCup-Windows.bat`. Windows runs the supplied executables directly and needs no Wine.

Both launchers build the application and dependencies, then start the original server, monitor, and two teams of five Jason agents. Select **Kick Off** in the monitor. Press Enter in the launcher to stop the components.

Wine is local and is not included in Git. Download the [Wine 11.0 macOS package](https://github.com/Gcenx/macOS_Wine_builds/releases/tag/11.0_1), extract it, and place `Wine Stable.app` at the project root.

## Develop

Open this directory as a **Gradle project in IntelliJ IDEA**, select JDK 21, and let Gradle sync. Edit the files in `agents/` to change the policy; restart players to load changes.

```sh
# macOS / Linux: compile, run the automated tests, and prepare runtime libraries
./gradlew test installDist

# Run a single Jason player against an already-running server
./gradlew run --args="-host 127.0.0.1 -team Carleton"
```

On Windows use `gradlew.bat` in place of `./gradlew`. No global Gradle or Jason installation is necessary. Automated tests use a local UDP fixture and do not require Wine or the soccer simulator.

See [DEVELOPMENT.md](DEVELOPMENT.md) for the BDI data flow, percept/action contracts, testing, and team workflow.

## Project layout

| Path | Purpose |
| --- | --- |
| `agents/player.asl` | Shared AgentSpeak beliefs, rules, goals, and plans |
| `agents/goalie.asl`, `defender.asl`, `attacker.asl` | Plans for each role |
| `src/main/java/JasonBrain.java` | Embedded Jason engine and percept/action bridge |
| `Demo/Krislet` | Existing Java UDP client/parser and legacy Java controller |
| `src/test/java` | Jason behavior and UDP integration tests |
| `build.gradle`, `gradlew`, `gradlew.bat` | Reproducible cross-platform build |
| `Demo/rcssserver-14.0.3-win` | Course-supplied server and dependencies |
| `Demo/rcssmonitor-14.1.0-win` | Course-supplied monitor and dependencies |
| `Start-RoboCup-*` | Full match launchers for macOS and Windows |

## Team workflow

Clone the repository, create a feature branch, edit Java or AgentSpeak, run `gradlew test installDist`, then open a pull request. Do not commit Wine, Wine prefixes, Gradle caches, logs, or generated binaries. These paths are excluded by `.gitignore`.

The original `Demo/Krislet/TeamStart.bat` is a legacy entry point; use the root launchers, which include Jason on the classpath.

## Scope and validation

Each team has one goalie (player 1), two defenders (2, 3) and two attackers (4, 5). The goalie stays near the goal and clears close balls, defenders stay in our half and tackle nearby balls, attackers chase, dribble and shoot. Players return to their kick-off positions after a goal. Passing and player communication are not done yet.

The test suite executes the real Jason interpreter and actual AgentSpeak policy, including two teams of five clients over local UDP. It is not a substitute for playing a full match against the legacy Windows simulator. The Windows launcher still requires validation on Windows hardware.

## Upstream components

The bundled server/monitor binaries retain their original notices in `Demo`. Jason is LGPLv3; Gradle is Apache-2.0. These are separate dependencies; no blanket license is assigned to the upstream components.
