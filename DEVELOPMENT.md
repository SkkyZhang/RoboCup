# Development guide

## Open the development environment

Open the project directory in IntelliJ IDEA and import `build.gradle`. Use the Gradle wrapper and JDK 21. Open `agents/player.asl` for soccer decisions and `src/main/java/JasonBrain.java` for the protocol bridge. IntelliJ can edit AgentSpeak as plain text; the build and tests check it with the Jason parser, without requiring an IDE plugin.

Run the **Build and Test** shared Gradle configuration, or use the IDE terminal:

```sh
./gradlew test installDist
```

On Windows run `gradlew.bat test installDist`.

## Runtime architecture

```text
RoboCup server -- UDP --> Krislet / VisualInfo
                              |
                         latest-frame queue
                              |
                       JasonBrain.perceive()
                              |
                 beliefs + AgentSpeak plans/rules
                              |
                         JasonBrain.act()
                              |
                    Krislet -- UDP --> server
```

Each player has its own socket, Jason belief base, intention state, and worker thread. The UDP receiver queues only the latest complete visual frame. Each frame is processed to quiescence before the next, with a safety budget of 256 reasoning cycles. Actions are limited to one body command per processed frame.

This uses Jason's embedded BDI engine. A `.mas2j` launcher is not needed because each existing Java player initializes its own Jason agent directly. No JADE platform is started.

## Percept contract

| Belief | Meaning |
| --- | --- |
| `player_number(N)` | Simulator-assigned uniform number |
| `side(l)` / `side(r)` | Assigned field side |
| `play_mode(Mode)` | Latest referee mode (`goal_l_3` is given as `goal_l`) |
| `tick(T)` | Latest simulator visual time |
| `ball(D, A)` | Visible ball distance and relative angle |
| `goal(D, A)` | Visible opponent goal distance and relative angle |
| `own_goal(D, A)` | Visible own goal distance and relative angle |

Messages from teammates, opponents and coaches (`hear` with a direction or coach name) are accepted but not used yet. Any message the client cannot read is logged and skipped, so it never stops a player.

Distances are metres and angles are degrees, relative to the player. Objects without a known distance are not exposed. Jason removes old perceptual ball/goal beliefs when they are no longer visible.

## AgentSpeak policy

The policy is split into four files. `player.asl` includes the other three.

| File | Content |
| --- | --- |
| `player.asl` | role table, kick-off positions, shared rules, frame handling, shared skills (`!go_to_ball`, `!shoot`, `!clear`, `!go_back`, `!watch_ball`) |
| `goalie.asl` | player 1: `!keep_goal` |
| `defender.asl` | players 2 and 3: `!defend` |
| `attacker.asl` | players 4 and 5: `!attack` |

Each new `tick` runs `!update_position` and then `!play`, which picks the role goal through `my_role(R)`. In `before_kick_off` and after a goal (`goal_l`, `goal_r`) players move back to their `home` position once. The belief `last_x(X)` is a rough x position taken from whichever goal is in view; the goalie and defenders use it to stay near the goal or in our half. The goalie only clears the ball (no catch).

Supported external actions are `move(X,Y)`, `turn(Angle)`, `dash(Power)`, and `kick(Power,Angle)`. Java checks argument counts and finite values, clamps protocol bounds, sends the command, and reports action completion to Jason. Soccer policy belongs in `.asl`, not in a second Java decision tree.

To compare with the original Java baseline, use:

```sh
./gradlew installDist
java -Drobocup.controller=legacy -cp 'build/install/robocup/lib/*' Krislet -host 127.0.0.1 -team Legacy
```

For Windows use double quotes around the classpath. Run a server first, and avoid exceeding five players if evaluating a 5-v-5 match.

## Tests and debugging

- `JasonBrainTest` drives actual percepts through the Jason interpreter. It checks behavior, side-dependent goal selection, removal of old beliefs, direction-only observations, shutdown, and an edited AgentSpeak plan.
- `RoboCupUdpTest` runs the real client/parser/engine against a local UDP fixture, including two independent teams of five agents.
- Reports: `build/reports/tests/test/index.html`.
- Full-match build log: `logs/build.log`.
- Player decisions: `logs/Carleton-1.log`, etc. Each executed action is logged.

The fixture validates the integration contract; it does not simulate physics, competition rules, or Wine graphics. Test a full match manually on macOS and Windows before submitting.

## Team tasks

A useful split is AgentSpeak tactics, Java perception/action integration, and testing/evaluation plus documentation. Review policy changes through pull requests and keep both platform launchers working.
