RoboCup with Jason BDI - macOS and Windows

macOS: Double-click Start-RoboCup-Mac.command.
Windows: Double-click Start-RoboCup-Windows.bat.

Both platforms require JDK 21. First build requires Internet access to download
Gradle 8.14.3, Jason 3.3.0, and their dependencies. No global Gradle install is needed.
Windows: Set JAVA_HOME to the JDK directory or put its bin directory on PATH.
Mac: Keep Wine Stable.app at the project root; Apple Silicon also needs Rosetta 2.

The launchers build the project, then start the server, monitor, and two teams
of five Jason agents. Choose Kick Off in the monitor's referee menu.
Return to the launcher and press Enter to stop all of its components.
On Windows use Enter instead of closing the console so cleanup can run.

Open this folder as a Gradle project in IntelliJ IDEA, with JDK 21.
Edit agents/*.asl (player.asl + one file per role); restart players after edits.
Edit src/main/java/JasonBrain.java for the Java/Jason bridge.
Java UDP and parsing code remains under Demo/Krislet.

Build and test: ./gradlew test installDist (Mac), gradlew.bat test installDist (Windows).
Build output: build/install/robocup/lib. Tests do not require Wine.
Detailed instructions: README.md and DEVELOPMENT.md.
Logs: logs/build.log and the per-player log files.

Wine: https://github.com/Gcenx/macOS_Wine_builds/releases/tag/11.0_1
Keep Wine and wine-prefix local and outside version control.
The Windows launcher uses a process-only PowerShell execution policy; it does
not change the saved system execution policy.
Only run one local simulator at a time (UDP ports 6000, 6001, and 6002).
After a crash, close leftover components before removing a stale .running folder.
The original Demo/Krislet/TeamStart.bat is retained for reference; use root launchers.
The Windows launcher still needs a full test on Windows.
