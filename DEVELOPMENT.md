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
| `teammate(N, D, A)` | Visible identified teammate's number, distance and relative angle |
| `teammate_ball(N, D)` | Distance between that visible teammate and the visible ball, from relative geometry |
| `opponent(D, A)` | Visible player with a known different team; uniform number is not required |
| `ball_report(N,D,T)` | Fresh own-team radio report of player N's ball distance |
| `chaser_assignment(S,N)` | Captain's immutable chase lease for slot S |
| `restart_touch_blocked` / `restart_taker(N)` | Local second-touch guard and known restart taker excluded from chase bids |
| `restart_epoch(T)` | Time of the latest new referee stoppage |
| `confirmed_touch(T)` | Lower-bound time of a new successful kick reported by the server body counter |
| `ball_motion(R,A)` / `ball_path(T,D,A)` | Observed relative velocity and short closest-approach geometry |
| `field_position(X,Y)` / `attack_axis(X,Y)` / `ball_field(X,Y)` | Bounded landmark/motion localisation and currently observed ball position |
| `position_age(T)` / `heading_age(T)` | Age of the latest position and two-landmark heading fix |
| `ball_memory(D,A,Age)` / `ball_memory_field(X,Y,Age)` | Ball estimate for at most three cycles after it disappears |
| `teammate_memory(N,D,A,Age)` / `teammate_velocity(N,VX,VY)` | Short identified-player memory and observed motion in body coordinates |
| `opponent_memory(D,A,Age)` / `opponent_line(X)` | Short opponent memory; conservative second-highest X from two distinct opponents; aged positions pulled backward |
| `goal_crossing(T,Y)` | Decay-aware projection to the keeper interception line X=-50, at most 12 cycles ahead |
| `tackle_available` / `tackle_locked` / `tackle_shape(L,W,E)` | Server tackle availability, recovery and shape parameters |
| `self_velocity(VX,VY)` | Fresh body-frame player velocity for braking |
| `ball_velocity(VX,VY)` | Ball velocity including fresh self motion; omitted when unknown |
| `kick_model(Rate,Decay,Max)` | Effective kick rate at current contact, ball decay and speed cap |
| `chase_period(P)` / `requested_view(Width)` | Shared lease length and requested vision width |
| `is_goalie` / `catch_available` / `catch_range(L)` | Actual registration, cooldown availability and configured reach |

Server-labelled teammate radio is used for coordination. Opponent and coach messages cannot grant chase leases. Any message the client cannot read is logged and skipped, so it never stops a player.

Distances are metres and angles are degrees, relative to the player. Objects without a known distance are not exposed. Jason removes old perceptual ball/goal beliefs when they are no longer visible.

## AgentSpeak policy

The policy is split into seven files. `player.asl` includes the other six.

| File | Content |
| --- | --- |
| `player.asl` | role table, kick-off positions, shared rules, frame handling, shared skills (`!go_to_ball`, `!shoot`, `!pass`, `!carry`, `!go_back`, `!watch_ball`) |
| `goalie.asl` | player 1: `!keep_goal` |
| `defender.asl` | players 2 and 3: `!defend` |
| `attacker.asl` | players 4 and 5: `!attack` |
| `offside.asl` | conservative offside line, pass eligibility and restart exceptions |
| `coordination.asl` | captain's future-dated chase leases and distance reports |
| `support.asl` | wide/forward and rear support points, coordinate conversion and running |
| `restarts.asl` | referee ownership, pass-first restarts, receiver support and opponent retreat |

Each new `tick` runs `!update_position`, `!adjust_view`, `!play`, and then `!coordinate`. `!play` dispatches through `my_role(R)` after applying restart and tackle-recovery rules. In `before_kick_off` and after a goal (`goal_l`, `goal_r`) players move back to their `home` position once. The belief `last_x(X)` is a rough x position taken from whichever goal is in view; the goalie and defenders use it to stay near the goal or in our half. The registered goalkeeper prioritises a legal catch, a short-horizon interception, and goal coverage; it looks for an unmarked outlet after possession.

Supported body actions are `move(X,Y)`, `turn(Angle)`, `dash(Power)`, `dash(Power,Direction)`, `kick(Power,Angle)`, `catch_ball(Angle)` and `tackle(Power)`. `view(normal|narrow)` uses the separate non-body vision command. `pass_ball(Receiver,Power,Angle)` sends a receiver notice and a kick together. Radio actions `report_ball(D)`, `report_touch(T)` and `assign_chaser(Slot,N)` use a separate one-message-per-visual-frame budget and encode at most 10 characters. Java checks argument counts and finite values, clamps protocol bounds, sends the command, and reports action completion to Jason. Soccer policy belongs in `.asl`. Java also enforces the referee-mode and second-touch protocol guard on every outgoing kick, including custom policies.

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

## Chase coordination and moving support

Player 4 selects one field chaser for each future **three-cycle** slot (300 ms
with the bundled 100 ms simulator step). A slot is immutable once announced.
Initial slot 0 belongs to player 4. Current visible teammate-ball distances beat
older radio reports; missing grants pause chasing rather than start competing
elections. Worst-case planned handoff still takes two slots, and dropped radio
can increase it. The captain reserves a new slot before sending successful-touch
feedback, so feedback cannot consume every opportunity to grant a receiver.
A current visible carrier can supersede an older intended recipient for the next
unfrozen slot. Radio reports are retained for 12 cycles but chase bids use only the latest
three cycles, avoiding old ball distances after a clearance. Two-metre
buckets plus uniform number break initial ties. The selected chaser is retained
while its bid remains valid unless a challenger is over 4 m closer (3 m for a
challenger within 6 m of the ball); valid pass intentions and
visible carriers still take priority. Defenders bid only within 15 m, but once
assigned they pursue beyond the ordinary X=-10 home boundary. Without a current
grant, field players hold and observe instead of running toward support.

Radio leases select one persistent chaser. During play_on, a non-owner within
6 m of the ball can recover immediately if the visible owner is over 3 m farther
away and no visible local teammate has a better claim. The old owner yields when
it observes the same clear advantage. At kicking distance, a field player can
act even with a missing grant or invisible owner, provided no visible teammate
has a better claim and no nearby lease owner retains priority. Equal-distance
candidates use uniform number; equal-distance lease holders retain their role.
Goalkeeper possession, release cooldown, tackle recovery and restart protection
still take priority. Stale intended receivers do not override a clearly nearer
recovery candidate. Partial vision and packet loss can temporarily leave players
with different information; this local recovery exception is not a proof of
exclusive pursuit under every sensor/network failure.

Attackers request a point up to 24 m forward and 10 m wide, inside a forward-facing
carrier's normal 90-degree view. The old 6 m/8 m outlet was about 53 degrees to
the side and often invisible. Defenders offer a point 10 m behind and 9 m wide.
When localisation exists, waypoints are clipped inside the pitch and retained
for at most 30 cycles while the ball is behind the runner. This prevents turning
back to find the ball after every step, then turning forward again. A 1.5 m
arrival radius avoids oscillation. Nearby supporters move sideways away from a
carrier rather than rotate their body around it. Without an attacking reference,
players watch the ball; they do not create an offset that rotates with the body.

Two distinct observed opponents provide a conservative lower bound on the
true defensive line. Unidentified uniforms can still constrain the line; they
need not be known by number. If current views are incomplete, distinct identified
opponents are retained for at most three cycles, with X pulled backward by
1.2 m per elapsed cycle. This intentionally sacrifices some forward outlets.
Without that evidence, support stays behind the ball or in the own half. Saved
waypoints are capped again each frame; when the ball estimate expires, the
fallback waypoint is in the own half. Without field localisation, support uses
a rearward offset instead of an unverified 24 m forward run.

Pass eligibility checks the receiver's current position before applying a lead.
It requires own-half position, a behind-ball outlet or two opponents beyond the
receiver, with safety margins. A receiver may run forward after a legal pass.
Throw-ins, corners and goal kicks are exempt under the bundled server rules;
free kicks are not. Kickoff relies on the bundled referee's forced own-half
placement. This is still partial-vision prevention, not access to the referee's
hidden persistent offside-candidate list. Historical candidate marks, quantised
observations, collisions and missed touches can still cause a foul. Server 14.0.3
calls offside when a marked candidate approaches within 2.5 m, even without a
kick/tackle command; do not substitute newer-version rules.


The support principles follow FIFA Training Centre, *Offensive technique and
combinative style* (July 9, 2024):
https://www.fifatrainingcentre.com/en/practice/talent-coach-programme/sessions/offensive-technique-and-combinative-style.php
The offsets, thresholds and radio protocol are this project's implementation
choices, not numerical recommendations from FIFA.

Passing uses a visible or at most three-cycle remembered field teammate 4–38 m away. Passes beyond 22 m require at least 8 m of forward progress and a wider 3.5 m clear corridor. It rejects opponents within
2.5 m of the pass segment or 4 m of the receiver, and checks a 2 m overshoot margin
inside the field when localisation is available. Among safe outlets it ranks
forward progress minus a distance penalty, with uniform number breaking ties.
Sideways and backward outlets are allowed, particularly to escape pressure.
An open shot within 32 m takes priority over a pass for either field role.
Shots test the goal centre and targets 4.8 m to either side with a narrower 1 m
blocking corridor: a central goalkeeper must not veto both corners. Landmark
localisation supplies goal targets even if the goal object is not visible;
otherwise offsets approximate the goal mouth from the visible centre. The
player turns first if the selected target is more than 60 degrees off its body.
Shot power is 100. ASL chooses a desired pass arrival speed (0.55 m/cycle normally,
0.9 under pressure), then computes initial speed as arrival speed plus
`(1 - ball_decay) * distance`, capped by the server speed limit. It subtracts
observed ball velocity and divides the resulting acceleration by the effective
kick rate, accounting for ball distance and bearing at contact. This is continuous
across the old 22 m power boundary and can cancel lateral ball motion. Velocity
requires fresh body and visual motion; otherwise the solver assumes a stationary
ball. The estimate uses server default player geometry/rate, not individual
heterogeneous player-type calibration, and does not remove actuator noise.
Arrival speed and reception still require full-match tuning.

`pass_ball(N,P,A)` sends the own-team `pN` receiver notice before the kick. The
captain prioritises that receiver for the next *unfrozen* lease. It cannot replace
an already announced owner. Handoff may therefore take up to two slots; loss of
a pass notice may delay it further. The passer yields for six cycles and players
avoid passing straight back to a recent sender for 18 cycles. Pass notices expire
after 18 cycles; only the captain's normal future lease authorises chasing.
The pass notice uses the frame's radio budget instead of a routine report/grant.

Normal kick skills have a two-cycle minimum interval; restart protection is independent.
With no safe pass or shot, ASL tries 16, 10, 5, then 2 m pushes, requiring a clear
corridor and a 3 m infield travel margin. An opponent within 2.5 m limits the
choice to a 2 m touch. The same kick solver targets an arrival speed of 0.18,
so existing ball momentum changes the required power and direction. In a localised
defensive third (X < -30), pressure with no outlet can justify a 30 m clearance
with arrival speed 0.7, a clear corridor and a 32 m infield travel margin.
If surrounded it turns to scan instead
of repeatedly kicking into an opponent. A running receiver is led by up to six cycles when observed motion is valid
and the predicted lane/endpoint are safe. Otherwise the current target is used.
Opponents remembered for up to four cycles enlarge blocking/marking margins by
age. Unseen players, noise, movement and actual kick physics still permit errors.

## Restarts and second-touch protection

`restarts.asl` handles both sides' kick-offs, free kicks, indirect free kicks,
throw-ins (`kick_in`), corners, goal kicks and goalkeeper catch restarts. Only the
side named by the referee may take the restart. The taker passes to a safe visible
outlet instead of entering the normal carry policy. With no outlet it scans;
after 20 cycles it can release toward a verified clear 12 m (or 6 m) infield outlet
and name a teammate to chase it. It never follows that release with a dribble.
Non-takers stay in their own half during kick-off; opponents retreat toward a
10 m separation during the other side's restart. Fault/offside pauses wait.

A sent restart kick sets a Java second-touch guard. `play_on` does **not** clear
it: the server announces that mode after the first kick, before another player
has necessarily touched the ball. Neither the two-cycle kick cooldown nor the
six-cycle pass yield timer clears the guard. Restart passes use `qN` instead of
`pN`, allowing the captain to keep the taker out of subsequent chase bids even
after the ordinary pass notice expires. Already frozen leases remain immutable.

The guard clears on a new referee stoppage, a visible other player's `k` flag
within 1 m of the ball in a later cycle, or a fresh own-team confirmed-touch
message. The client now reads `sense_body` successful-kick counters and emits
`tT` after the counter rises. T is the *previous* body sample time: when packets
are dropped this is a conservative lower bound, never an invented recent touch.
Only a time strictly after the restart kick can release the guard. An initial
counter sample, outgoing kick command, nearby player, pass intent, future report,
or stale/reordered body packet is insufficient. Reports use the existing radio
budget and are never accepted from an opponent or coach.

Visual touch detection remains observational: kicking flags describe an attempted
kick, and noisy relative geometry cannot prove exact contact. Body-counter
reports are stronger evidence for teammates. Missed visual/audio evidence may
leave a taker waiting until a later confirmed touch or stoppage; there is no
unsafe timeout that silently allows another kick. Restart modes and constants
follow the bundled server's standard field/rules configuration. Match validation
is still needed for referee timing, communication loss and physical reception.

Rules and protocol references:
https://rcsoccersim.readthedocs.io/en/latest/overview.html#free-kick-faults
https://rcsoccersim.readthedocs.io/en/latest/soccerserver.html

## Goalkeeper protocol and interception

Both platform launchers explicitly start the first player with `-goalie true`.
The client requests protocol 14 and `(goalie)` during registration; an ASL role
alone does not give server catch permission. For manual launches, use:

```sh
java -Drobocup.root=. -cp 'build/install/robocup/lib/*' Krislet -team MyTeam -goalie true
```

Other players omit the flag or use `-goalie false`. Launch the keeper before the
other members of a fresh team. Clients start with normal high-quality vision.
ASL requests narrow vision only for a centred close threat with fresh keeper
localisation, or a centred nearby ball being chased by a field player. Wide
passing/localisation visibility returns when these conditions fail; visual messages with a repeated simulator time do not issue duplicate
body commands. Server and monitor binaries/configuration are unchanged.

Java exposes `ball_motion(RadialChange,AngularChange)` only when both velocity
fields were observed, and `ball_path(Time,Distance,Angle)` is the closest approach
along constant relative velocity over at most three simulator cycles. ASL decides
whether and how to intercept. Missing velocity is unknown, not zero. This is a
short extrapolation: decay, wind, future player acceleration and observation
noise still affect the actual shot. A fast ball can still cross between visual
samples; no claim of a guaranteed save is made.

`FieldGeometry` acquires heading from two separated landmarks. For up to eight
cycles, a recent heading and one landmark can refresh position; with fresh body
speed, missing landmarks allow short dead reckoning. Turns use the server moment
`desiredAngle * (1 + inertia * speed)`, bounded to the allowed moment, and the
model rotates body axes without rotating existing world velocity. This avoids
many repeated under-steered turns at speed. The latest two-landmark heading age
is kept separately: catch permission requires heading age <=3 and position age
<=1, registration, `play_on`, a legal-area margin, configured reach (capped at
1.2 m), and the server catch cooldown. Rough `last_x` never authorises catching.
No trainer/fullstate feed is used. Body commands inferred as executed may be
wrong after packet loss; later landmark fixes correct them.

Positioned keepers cover the ball-to-goal angle on X=-49 with a small 0.5 m
arrival radius, rather than waiting in the centre or using a 1.5 m lateral dead
zone. Observed ball motion plus fresh self velocity projects a decay-aware
crossing at X=-50. ASL decides whether to move there, using direct side/backward
dash for urgent short movements, or a purposeful turn for a longer reposition.
An eligible visible ball is caught before other actions. A high-chance foot
block is allowed just beyond catch reach when crossing is imminent and the
server reports tackle availability. Distribution release cooldown does not
suppress a new legal catch after another player has touched the ball.

After possession a safe outlet is preferred. Without one the keeper scans at
most once every three cycles, and after 20 cycles may release a small ball into
verified infield space, then yield for six cycles. A catch command is an attempt,
not proof the simulator accepted it. Goals are still possible between samples,
from uncertain state or physically unreachable shots; there is no guaranteed save.

A stationary nearby player is not a wall: contact and catching are simulator
physics/actions. The bundled config has 100 ms simulation steps, 150 ms normal
visual sends and a 3 m/cycle maximum ball speed. Increasing dash power alone
cannot address missing catch registration or skipped visual samples.
Protocol reference: https://rcsoccersim.readthedocs.io/en/latest/soccerserver.html

## Validation scope

The automated tests exercise the real Jason plans, visual/parser geometry, radio
lease handoff and dropped grants, moving support, goalkeeper catch bounds/cooldown,
registration, both-side restart guards, referee pauses, successful-touch reports, and actual UDP command encoding. `ReactionTest` adds close contests, inertia,
sensor memory, predictive keeper movement, lead passes and a 65-frame closed-loop
support run with directional-dash quantisation and motion decay. These fixtures
are not the server's full ball/collision/stamina model. Policy files are explicit
Gradle test inputs so an ASL-only edit cannot silently reuse old test results.
Full matches and Windows desktop execution still require testing.

## Investigating reaction and rotation

Search is paced to one 40-degree body turn per three cycles. Supporting players
use stable world waypoints; close movement uses directional dash. A purposeful
turn toward a distant ball remains useful for sprint speed. Generic tackle is
reserved for a nearby opponent contest outside kick reach, with estimated success
>=0.7; its server-reported recovery suppresses further body actions. No tackle is
sent during a restart. These thresholds are project choices requiring match tests.

Sensor memory holds a missing ball for at most three cycles, an identified
teammate for three, and an identified opponent for four. Observed velocity is
used where present; otherwise memory holds its last position rather than claiming
a measured zero velocity. Memory is separate from currently visible percepts.
A fresh visible ball is always required for a kick, catch or tackle.

## Midfield stall and kick pacing regression

The December 7 match log around cycle 964 showed a stationary ball near (2.81,1.79)
and defenders repeatedly crossing their X=-10 home boundary. The captain assigned
those defenders, but the role plan sent them home as soon as they advanced. An
explicit chase assignment now overrides that boundary, and loss of a grant no
longer sends a runner back to support. Four-metre selection hysteresis reduces
noisy handoffs without allowing two chasers for one slot.

Before turning toward a loose ball, a chaser brakes if its fresh velocity points
away from the target. Physical player decay remains enabled. Kickoff has no
special low-power rule: the no-receiver fallback uses the distance solver while
retaining the restart second-touch guard. Action logs now include simulation tick
and play mode so a future screenshot can be matched to a decision.

Regression tests include a moving defender crossing the old home boundary to
recover a stationary midfield ball, missing grants, noisy bids, braking, kickoff
second-touch protection and kick-vector compensation. These run the real ASL
with simplified motion fixtures, not a complete simulator match replay.

## Goalkeeper emergency action priority

A current legal catch precedes the distribution wait marker. Catch availability
and referee mode still enforce the server cooldown and legal play state. Urgent
interception uses directional dash directly, including side/back targets; body
alignment is reserved for quiet cover positioning with a visible ball over 18 m
away. A projected save destination survives a missing visual ball for at most
three cycles. During that window the keeper continues toward the field waypoint,
or holds if its pose is unavailable, instead of starting a search/homeward turn.
Fresh visible-ball decisions supersede this bounded memory. Tests cover both
sides, sideways/behind-body catching, stale distribution state, direct lateral
interception, missing observations and prediction expiry. Full-game save rate
is not established by these sensor-sequence tests.

## Offside and loose-ball recovery validation

`OffsideRecoveryTest` covers both-side pass eligibility, absent/partial defensive
observations, anonymous uniforms, restart exemptions, conservative support,
player 4 recovering a new ball while player 3 holds the old lease, the old
chaser yielding, equal-distance stability, immediate first touch and obsolete
pass recipients. Existing passing tests now provide legal defensive positions
instead of assuming an unseen defensive line. Simplified closed-loop support
also verifies convergence at a conservative waypoint when defenders are unknown.
These are real Jason policy/sensor tests; full-match offside rate and simultaneous
recovery under real radio loss remain to be measured.

## Goal-kick orbit regression

The screenshot near cycle 3289 matched a goal_kick_l stall: the keeper passed to
player 3 inside the penalty area at cycle 3184, and the server remained in restart
mode until its drop-ball timeout at 3365. The old close-support direction was
nearly tangent to the ball, causing repeated circular dashes. Close supporters
now dash radially away. Opponent-restart retreat also uses direct translation,
avoiding a turn-away/lose-ball/turn-back loop. Goal-kick receivers and fallback
targets must be outside the penalty area with margin; a 25 m fallback is available
when verified clear and infield. Second-touch guards remain in force. Regression
tests cover the recorded supporter position, outward progress, opponent-restart
retreat and a decay-based goal-kick exit. Full simulator collision/noise behavior
still requires match verification.

## Missed-pass recovery

A named receiver keeps normal vision rather than narrowing while a pass is
active. For a nearby reception target (within 12 m), directional dash precedes
body alignment, with the existing away-velocity brake still first. A separate
body-frame ball track survives missing field landmarks for at most three cycles,
compensating commanded turns, recent self motion and ball decay. It is available
only as a receiver's movement estimate; visible-ball requirements for kicks,
catches and tackles remain unchanged. After three cycles, the prediction can
only orient the receiver for up to six cycles, then ordinary paced search resumes.
Lease changes, nearer-player handoffs, restart restrictions and release cooldown
still apply. Missing velocity assumes a stationary ball and missing self speed
assumes zero displacement, so these bounded predictions are approximate. Tests
cover a pass crossing behind player 3, loss of landmarks, visibility widening,
expiry, body-turn compensation, no blind kick and a subsequent lease handoff.

### Rehearsed centre kick-off

`agents/restarts.asl` assigns centre kick-offs exclusively to player 4, independently of the chase lease. Players 2 and 3 move to (-12, -10) and (-12, 10); player 5 opens to (-6, 18), and player 1 stays at (-50, 0). Coordinates use the team's attacking frame on both sides. Non-takers remain in their own half until play_on.

Player 4 selects the nearest safe visible/briefly remembered defender behind the ball (number breaks near ties), announces the receiver, and passes with distance/velocity-based power and arrival speed 0.7. A marked receiver or blocked lane is rejected. Without a verified outlet it scans rather than releasing blindly after a timeout. The existing second-touch guard remains active until another confirmed touch. After release, ordinary support/offside rules move the taker and other non-receivers into support; the nominated receiver can meet the ball immediately for up to 18 cycles after the observed kick-off setup, without waiting for a lease. Normal recovery and lease selection then continue.

`KickoffTest` covers mirrored kick-offs, defender selection, useful backward pass power, second-touch protection, non-taker exclusion, and immediate reception without a delivered lease. Tests use Jason sensor fixtures, not a full simulator match.

### Corner restart outlets

At cycle 546 of the reported match, University 5 was at (-51.1501, -32.7708), beside the stationary corner ball (-51.5, -33). Its log repeatedly selected turn(40). The generic fallback considered only forward and diagonal-forward directions, which cannot satisfy the infield margin at the attacking corner. `restarts.asl` now offers three inward/backward corner destinations, retains corridor and pitch checks, and gives non-takers interior receiving/support stations. Normal safe passes still have priority; the fallback still requires localisation, kicking reach, the restart wait, and an unblocked lane. Second-touch protection is unchanged.

`CornerRestartTest` covers mirrored corner geometry for both teams and both touchlines, inward release, blocked-lane rejection, second-touch protection, and interior receiver movement. These are sensor-fixture regressions, not a live full-match verification.

### Independent gaze and bounded search

`JasonBrain` reads timestamped head_angle feedback and exposes body-relative visual bearings to every existing geometry, velocity, kick, catch and ASL consumer. It reparses into a separate visual packet before correcting angles, leaving the socket packet unchanged. Speed direction is converted from the sensor's head-relative frame. Future sensor timestamps are not applied to older visual frames. A pending neck command supplies a temporary orientation prediction when its confirmation has not arrived; further neck commands require fresh feedback.

ASL `look(A)` requests a body-relative gaze, independent of the one-body-action budget. The bridge accounts for a body turn already issued in the same frame, clamps the resulting neck target to +/-90 degrees and suppresses adjustments smaller than three degrees. `!observe` follows the visible ball, then a bounded trajectory hint, after movement. A watch-only player keeps its body still when a neck glance suffices. Without fresh head feedback the previous body-only policy remains available.

The three-cycle egocentric ball track now supports every assigned chaser, not just a notified pass receiver. It never authorises a blind kick or catch; an outgoing kick invalidates the old trajectory. Search first checks the recent direction, then sweeps the neck left/right before turning the body to a new sector after nine cycles. Seeing the ball resets that sweep.

`NeckObservationTest` checks simultaneous dash/gaze, immutable raw packets, landmark localisation, speed and ball velocity conversion, catch bearings, same-cycle body-turn compensation, future sensor ordering, short non-receiver pursuit and bounded search. The ten-cycle no-ball fixture produces one body turn instead of the four generic 40-degree turns in the previous policy; this is not a measured full-match improvement. Full simulator play still needs manual observation after restarting both teams.

Protocol reference: https://rcsoccersim.readthedocs.io/en/latest/soccerclient.html and https://rcsoccersim.readthedocs.io/en/latest/soccerserver.html .

### Gaze ownership during outlet searches

The reported kick-off freeze was reproduced at the recorded Carleton 4 position (-0.7765, -0.3276). Searching for a receiver issued a neck action, then automatic ball observation issued another in the same frame and reset the search epoch; the failed second action also prevented captain coordination. The ASL frame now clears a gaze ownership marker, and an outlet sweep claims it so automatic ball tracking cannot override that frame. A ball at kicking distance uses an outlet sweep rather than repeatedly restarting a ball search.

The regression drives successive frames with a 90-degree field of view, updated body/neck directions, proximity-visible ball and initially hidden rear receivers. It asserts at most one neck command per frame, uninterrupted captain radio, and an actual announced pass within 30 cycles. Full simulator replay remains a separate manual check.

### Slow-ball goalkeeper recovery

The recent goal at cycle 2043 showed the left goalkeeper moving toward a near-post shot but still about 1.67 m from the ball at cycle 2040. This particular replay does not demonstrate a missed legal catch: the gap exceeded the conservative 1.2 m catch range. The earlier policy clipped projected cover Y to +/-6.2 and applied full dash power even to small position corrections.

For a visible ball with measured velocity and fresh self speed, Java now publishes twelve decaying trajectory samples. ASL chooses the earliest sample within a conservative heuristic reach bound (0.5 m per cycle plus 0.8 m), for ball speeds <=1.0 m/cycle and destinations inside x=[-51.5,-38], |y|<=12. A visibly controlling teammate suppresses this slow-ball selection. This is an approximate reach bound, not a full heterogeneous-player dynamics solver. Catch remains highest priority.

Near-post cover may now extend to |y|=6.9. Nearby corrections below 1.1 m use proportional dash power; larger interceptions remain full power. Brief nearby ball tracking survives landmark loss. During catch cooldown an incoming ball at kicking distance uses a safe pass or a checked inward clearance before outlet scanning. Kick cooldown and legal restart guards remain intact.

`KeeperSaveTest` covers leading a rolling ball, recovery behind the old cover line, reduced power for small corrections, near-post positioning, catch priority, and foot clearance during catch cooldown. Full-match save rate has not been measured; restart both teams to load the updated distribution.

### Recovery while a restart touch is blocked

The subsequent replay showed University 1 releasing a goal kick at cycle 229, then remaining at world (47.8532, 9.0338) from cycle 237 until the goal at 346. The restart guard routed the goalkeeper to watch_ball, bypassing all recovery movement. It now routes to guard_goal: use the observed ball angle to recover cover, or return to (-49,0) with reliable localisation. Kicks and catches remain blocked until confirmed other-player contact. This deliberately does not infer legal contact from elapsed time or an unexplained returning ball.

Ordinary goalkeeper fallback also checks lateral distance from the central cover point, rather than treating every X<=-45 position as safely home. Tests mirror the recorded goal-kick sequence on both sides, assert recovery movement without a second touch, verify catch is restored after a confirmed teammate touch, and check central recovery after loss of ball near a post.

### Empty visual frames must advance the agent

The right team's four field players were stationary throughout play_on cycles 1010-1263. University 4 logged repeated rejected `(see TIME)` packets. The visual parser required a space and object payload after the time, so a captain looking into empty space stopped receiving reasoning ticks and stopped publishing chase assignments. VisualInfo now accepts a bare empty see packet and clears its object lists. This permits bounded search and radio coordination to continue without inventing a ball observation.

EmptyVisionTest covers bare empty packets, clearing a reused packet's old objects, malformed time rejection, and a captain receiving only empty vision while continuing to scan and assign a reporting teammate.

### Keeper-aware shots and a single lateral setup touch

Java exposes opponent_goalie(D,A) only for a currently visible opponent carrying the protocol goalie flag. ASL ranks clear goal-centre/side candidates by perpendicular separation from that observed keeper, with a small distance penalty and deterministic tie breaks. Without a recognised visible keeper it retains the previous lane-based selection. This is a geometric heuristic, not a goalkeeper reach-time or goal-probability model.

Attackers with possession in x=[34,46], |y|<=12 may make one 1.5 m lateral setup touch if a keeper is visible, no opponent is within 6 m, no shot has >=2.5 m keeper clearance, and the touch corridor/end margin is safe. Kick power uses the existing velocity-aware model with arrival speed 0.08. A maximum three-cycle observation window follows, cancelled by pressure (normal kick cooldown still applies). The subsequent shot is selected from actual new observations; no goalkeeper reaction is assumed. A 60-cycle cooldown prevents repeated setup touches. Existing lease, restart, pass and recovery rules remain active.

SmartShotTest verifies both sides' away-from-keeper aim, low-power lateral touch followed by an opposite-corner shot after observed keeper movement, no repeated feint, and immediate shots under pressure or with an already open corner. These sensor-fixture checks do not establish a higher full-match scoring rate.

### Verified receivers and interception-aware passes

Pass candidates now require an estimated deliverable ball trajectory after the capped kick, including existing ball velocity. The policy rejects endpoints beyond the resulting stopping distance and excessive remaining lateral drift. For each observed/recent opponent ahead of the passer, it estimates when the decaying ball reaches that opponent's projection onto the pass segment and rejects a corridor the opponent could reach using a conservative 0.8 m/cycle movement allowance after one cycle, plus control and observation margins. This is a local heuristic, not a guarantee against unseen opponents.

Receiver memory for passes is limited to one cycle. Moving-receiver lead is capped at three cycles and 2.5 m, and the final led endpoint is checked again for interception, marking, pitch boundaries and goal-kick exit. A rejected lead falls back to the checked current receiver position.

The previous restart fallback announced hardcoded receiver 4/5 while kicking into generic space. It now requires a real recent onside, unmarked receiver within 3 m of the destination and a deliverable, interception-checked trajectory. Without one, the taker continues searching rather than manufacturing a recipient after a timeout. This supersedes earlier documentation/tests that allowed outlet-free timeout releases and can increase restart wait time.

PassSafetyTest checks an opponent intercepting a statically clear lane, selection of an alternative receiver, preservation of safe forward passes, rejection of stale receivers and no blind restart release. Existing corner/goal-kick regressions now include a real outlet teammate. Full-match pass completion rate remains unmeasured.


### Arrival-based pursuit and defensive shape (2026-12-08)

- `InterceptionModel` publishes bounded, 30-cycle arrival estimates and a future ball rendezvous from current visual motion and fresh body speed. It includes ball decay, player momentum, acceleration, speed cap and turn delay. Server parameters override default movement constants. Missing teammate heading is now explicitly unknown, not zero.
- `coordination.asl` ranks eligible chase candidates by estimated arrival time, with distance-derived fallback, deterministic ties and reassignment hysteresis. Existing radio grants, possession priority and restart touch guards remain authoritative. No new radio format is required.
- `player.asl` pursues the predicted rendezvous only during play_on with a visible ball over four metres away. Nearby missed receptions retain immediate directional pursuit. Predictions never authorize blind kicks or catches.
- `support.asl` switches to goal-side cover and central screening when an observed opponent is within 1.5 m of the ball. Non-chasing player 2 stays behind x=-8 during attacks; the chase lease still permits that player to recover a loose ball. Coordinates are normalized for both sides and existing offside limits still apply.
- These are local, approximate estimates: no fullstate or monitor information is used. Player-type differences, stamina, dash-angle efficiency, collisions and observation noise are not fully modeled. Re-evaluation on each visual frame and fallback behavior remain necessary.
- Regression tests cover lead pursuit, stale observations, a farther but faster interceptor, unknown teammate orientation, turn/momentum costs, defensive retreat and mirrored covering positions. These tests do not establish a match win-rate improvement. For evaluation, run this branch against a fixed older version or a classmate's unchanged team using the course server/configuration, repeat with sides swapped, and record scores, turnovers, restarts and any freezes. Keep both versions and match logs fixed for each comparison; a same-policy self-play result is not evidence of an improvement.


### Contested small-touch loop (2026-12-08)

The inspected match replay kept the ball near (-16, 1.5) from roughly cycles 540 to 720. Carleton 5 and University 4 repeatedly kicked on the same three-cycle cadence with powers around 12–15. This was an active repeated-action stalemate, not a stopped controller.

After three pressured carry touches within two metres and with no gap over twelve cycles, ASL now considers a stronger eight-metre escape before repeating the small touch. It searches lateral/backward lanes, checks the pitch margin and obstacles, and varies preferred side and arrival speed by uniform number to reduce symmetric cancellation. Safe passes and shots still take precedence, and restart legality is unchanged. The escape resets the sequence; if no safe escape is observed, ordinary safety checks remain in force. This mitigates the observed pattern but does not guarantee escape from every collision or unseen opponent.
