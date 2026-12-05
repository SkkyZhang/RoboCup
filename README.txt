RoboCup Demo - macOS and Windows

GETTING STARTED
macOS: Double-click Start-RoboCup-Mac.command in Finder.
Windows: Double-click Start-RoboCup-Windows.bat in File Explorer.
Both launch the same server, monitor, and two teams of five Java players.
Select Kick Off in the monitor's referee menu to start play.
Return to the launcher and press Enter to stop its components.
On Windows, use Enter rather than closing the console so cleanup can run.

REQUIREMENTS
Both systems: JDK 21 (a JDK includes java and javac; a JRE alone is not enough).
macOS: Rosetta 2 on Apple Silicon and the bundled Wine Stable.app.
Windows: Set JAVA_HOME to your JDK folder, or add its bin directory to PATH.
Windows runs the .exe files directly and does not need Wine or Rosetta.
The .bat invokes Windows PowerShell with a process-only execution policy
so the local .ps1 launcher can run; it does not change the saved system policy.
Keep the launchers together with the Demo directory. Paths with spaces work.

SHARED DEVELOPMENT
Edit Java sources in Demo/Krislet. Both launchers compile these sources
on every start and put generated classes in build/classes.
Do not edit or share generated .class files as the source of truth.
The original TeamStart.bat is retained as a legacy file; use the new launcher.
Server settings: Demo/rcssserver-14.0.3-win/server.conf
Monitor settings: Demo/rcssmonitor-14.1.0-win/rcssmonitor.ini
Logs are written to logs; match logs may also appear in the server directory.
The launchers and this guide use English. Upstream code and binaries are retained.

GIT AND SHARING
Commit Demo source files, required .exe/.dll files, configs, launchers,
README.txt, .gitignore, and .gitattributes.
Do not commit Wine Stable.app, wine-prefix, build, logs, or .running.
Windows collaborators only need Demo, both Windows launcher files, and a JDK.
Mac collaborators also need a local Wine Stable.app next to the Mac launcher.
Wine package: https://github.com/Gcenx/macOS_Wine_builds/releases/tag/11.0_1
Use this directory as the Git repository root for the included ignore rules.

TROUBLESHOOTING
First Wine setup can take a minute. Check logs/wineboot.log if it fails.
For compilation errors, check logs/compile.log.
Only run one local server at a time; it uses UDP ports 6000, 6001, and 6002.
After a crash, close leftover RoboCup components, then remove the empty
.running directory only after confirming no launcher is still running.
On macOS, cleanup stops Wine processes in this project's wine-prefix.
Do not use that prefix for unrelated Windows applications.

VALIDATION
Wine 11.0 starts and the shared Java sources compile on this Mac.
The Mac launcher passes Bash syntax validation.
The Codex shell cannot initialize Wine because its execution isolation blocks
the Wine background service. Launch from Finder for a full desktop test.
The Windows launcher has not been run on a Windows computer.
