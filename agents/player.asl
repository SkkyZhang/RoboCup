// Shared part of the team: roles, kick-off positions, common rules and skills.
// Percepts: tick(T), player_number(N), side(l|r), play_mode(Mode),
//           ball(D, A), goal(D, A) = opponent goal, own_goal(D, A).
// D is distance in metres, A is direction in degrees relative to the body.

{ include("goalie.asl") }
{ include("defender.asl") }
{ include("attacker.asl") }
{ include("coordination.asl") }
{ include("support.asl") }
{ include("restarts.asl") }
{ include("offside.asl") }

// ---------- Roles and kick-off positions ----------

role(1, goalie).
role(2, defender).
role(3, defender).
role(4, attacker).
role(5, attacker).

home(1, -50,   0).
home(2, -35, -12).
home(3, -35,  12).
home(4, -12,  -6).
home(5, -12,   6).

my_role(R) :- player_number(N) & role(N, R).

// ---------- Play modes ----------

// Modes where players may use move to go back to their kick-off position.
positioning_mode(before_kick_off).
positioning_mode(goal_l).
positioning_mode(goal_r).

positioning :- play_mode(M) & positioning_mode(M).
playing :- play_mode(M) & not positioning_mode(M) & M \== time_over.

// ---------- Common rules ----------

can_kick :- ball(D, _) & D <= 1.0.
facing_ball :- ball(_, A) & math.abs(A) <= 10.
ball_near(Max) :- ball(D, _) & D <= Max.
// Aim across the goal mouth; the goalkeeper blocks one lane, not every shot.
shot_side(0). shot_side(-4.8). shot_side(4.8).
shot_point(D, A) :- field_position(_, _) & shot_side(Y) & field_target(52.5, Y, D, A).
shot_point(D, A) :- not field_position(_, _) & goal(D, A).
// Without localisation, offset either side of the observed goal centre.
shot_point(D, A) :- not field_position(_, _) & goal(D, Centre)
    & shot_side(Y) & Y \== 0 & Offset = math.atan(Y / D) * 180 / math.pi
    & B = Centre + Offset & norm(B, A).
shot_option(D, A) :- shot_point(D, A) & D <= 32 & not lane_blocked(D, A, 1.0).
// Compare clearance at the observed keeper, with a small distance penalty.
// No hidden keeper location: when the goalie is unseen retain ordinary lanes.
shot_clearance(D, A, Gap) :- opponent_goalie(KD, KA)
    & R = (KA - A) * math.pi / 180 & Along = KD * math.cos(R)
    & Along > 0 & Along < D & Gap = math.abs(KD * math.sin(R)).
shot_clearance(D, A, 0) :- opponent_goalie(KD, KA)
    & R = (KA - A) * math.pi / 180 & Along = KD * math.cos(R)
    & (Along <= 0 | Along >= D).
shot_score(D, A, S) :- shot_option(D, A) & shot_clearance(D, A, Gap) & S = Gap - D * 0.03.
better_shot(D, A, S) :- shot_score(OD, OA, Other) & Other > S + 0.01.
better_shot(D, A, S) :- shot_score(OD, OA, Other) & math.abs(Other - S) <= 0.01 & OD < D - 0.01.
better_shot(D, A, S) :- shot_score(OD, OA, Other) & math.abs(Other - S) <= 0.01
    & math.abs(OD - D) <= 0.01 & OA < A.
shot_target(D, A) :- not opponent_goalie(_, _) & shot_option(D, A).
shot_target(D, A) :- shot_score(D, A, S) & not better_shot(D, A, S).
clean_shot :- shot_option(D, A) & shot_clearance(D, A, Gap) & Gap >= 2.5.

// One controlled lateral touch, only with space and a visible goalkeeper.
// The follow-up re-evaluates the actual keeper position; movement is not assumed.
feint_ready :- not last_feint(_).
feint_ready :- last_feint(T) & tick(Now) & Now - T >= 60.
feint_side(1). feint_side(-1).
feint_target(D, A) :- play_mode(play_on) & field_position(X, Y) & X >= 34 & X <= 46
    & math.abs(Y) <= 12 & opponent_goalie(_, _) & not under_pressure & not clean_shot
    & feint_ready & feint_side(Sign) & TY = Y + Sign * 1.5 & field_target(X, TY, D, A)
    & inside_travel(4, A) & not lane_blocked(4, A, 1.2).
+!feint : feint_target(D, A) & kick_solution(D, A, 0.08, P, KA) & tick(T)
    <- !strike(P, KA); -+last_feint(T).
in_shoot_range :- shot_target(_, _).

// Rough x position along the field from whichever goal is visible
// (own goal line at x = -52.5, opponent goal line at x = 52.5).
seen_x(X) :- goal(D, _) & X = 52.5 - D.
seen_x(X) :- own_goal(D, _) & X = D - 52.5.

// Keep a kick direction inside the server range [-180, 180].
norm(A, B) :- A > 180 & B = A - 360.
norm(A, B) :- A < -180 & B = A + 360.
norm(A, A) :- A >= -180 & A <= 180.

// Direction pointing straight away from our own goal.
away_from_own_goal(B) :- own_goal(_, A) & C = A + 180 & norm(C, B).

// ---------- Visible-player coordination ----------
// No hidden/global state: unknown or out-of-view players are not invented.
field_player(N) :- role(N, R) & R \== goalie.
// A nearby, visible goalkeeper has possession priority over field players.
keeper_has_ball :- teammate_ball(1, D) & D <= 2.0.

// Distances to the actual pass segment and receiver, rather than just an
// angular cone. A defender beside the receiver also makes a pass unsafe.
pass_blocked(D, A) :- lane_blocked(D, A, 2.5).
lane_blocked(D, A, Width) :- obstacle(OD, OA, Margin) & R = (OA - A) * math.pi / 180
    & Along = OD * math.cos(R) & Across = math.abs(OD * math.sin(R))
    & Along > 0 & Along < D & Across < Width + Margin.
receiver_marked(D, A) :- obstacle(OD, OA, Margin) & R = (OA - A) * math.pi / 180
    & Gap = math.sqrt(D * D + OD * OD - 2 * D * OD * math.cos(R)) & Gap < 4 + Margin.
// Do not immediately return a pass to its sender (break repeated one-twos).
recent_sender(N) :- pass_request(N, _, T) & tick(Now) & Now - T <= 18.
pass_receiver(N, D, A) :- teammate(N, D, A).
pass_receiver(N, D, A) :- teammate_memory(N, D, A, Age) & Age <= 1 & not teammate(N, _, _).
obstacle(D, A, 0) :- opponent(D, A).
obstacle(D, A, Margin) :- opponent_memory(D, A, Age) & Age <= 4 & Margin = 1 + Age * 0.7.
pass_option(N, D, A) :- pass_receiver(N, D, A) & field_player(N)
    & D >= 4 & pass_distance(D, A) & not recent_sender(N)
    & pass_delivery_safe(D, A) & restart_exit(D, A) & onside_receiver(D, A) & inside_receiver(D, A) & not pass_blocked(D, A) & not receiver_marked(D, A).
// Long passes require useful forward progress and a wider clear corridor.
pass_distance(D, _) :- D <= 22.
pass_distance(D, A) :- D > 22 & D <= 38 & forward_axis(UX, UY)
    & R = A * math.pi / 180 & Progress = D * (math.cos(R) * UX + math.sin(R) * UY)
    & Progress >= 8 & not lane_blocked(D, A, 3.5).
inside_receiver(D, A) :- not field_position(_, _).
inside_receiver(D, A) :- field_position(X, Y) & attack_axis(UX, UY)
    & R = A * math.pi / 180
    & TX = X + (D + 2) * (math.cos(R) * UX + math.sin(R) * UY)
    & TY = Y + (D + 2) * (0 - math.cos(R) * UY + math.sin(R) * UX)
    & TX > -50 & TX < 50 & math.abs(TY) < 32.
pass_score(N, S) :- pass_option(N, D, A) & forward_axis(UX, UY)
    & R = A * math.pi / 180 & Progress = D * (math.cos(R) * UX + math.sin(R) * UY)
    & S = Progress - D * 0.25.
// A keeper can still distribute to a known outlet while looking away from goal.
pass_score(N, S) :- pass_option(N, D, _) & not forward_axis(_, _) & S = 0 - D.
better_pass(N, S) :- pass_score(M, MS) & MS > S + 0.01.
better_pass(N, S) :- pass_score(M, MS) & math.abs(MS - S) <= 0.01 & M < N.
pass_target(N, D, A) :- pass_option(N, D, A) & pass_score(N, S) & not better_pass(N, S).
under_pressure :- opponent(D, _) & D <= 6.
close_pressure :- opponent(D, _) & D <= 2.5.
receiving_pass :- pass_request(_, N, T) & player_number(N) & tick(Now) & Now - T <= 18.
tracked_ball(D, A) :- ball(D, A).
tracked_ball(D, A) :- not ball(_, _) & ball_track(D, A, Age) & Age <= 3.
tracked_ball(D, A) :- not ball(_, _) & ball_memory(D, A, Age) & Age <= 3.
tracked_ball_field(X, Y) :- ball_field(X, Y).
tracked_ball_field(X, Y) :- not ball_field(_, _) & ball_memory_field(X, Y, Age) & Age <= 3.
kick_ready :- not last_kick(_).
kick_ready :- last_kick(T) & tick(Now) & Now - T >= 2.
released_ball :- released(T) & tick(Now) & Now - T < 6.

// Select arrival speed in ASL, then invert the kick model using observed ball
// velocity. A pass needs more pace under pressure, but should remain controllable.
pass_arrival(0.9) :- under_pressure.
pass_arrival(0.55) :- not under_pressure.
known_ball_velocity(VX, VY) :- ball_velocity(VX, VY).
known_ball_velocity(0, 0) :- not ball_velocity(_, _).
kick_solution(D, A, End, P, KA) :- kick_model(Rate, Decay, Max) & known_ball_velocity(VX, VY)
    & Speed = math.min(Max, End + (1 - Decay) * D) & R = A * math.pi / 180
    & AX = Speed * math.cos(R) - VX & AY = Speed * math.sin(R) - VY
    & polar(AX, AY, Accel, KA) & P = math.min(100, Accel / Rate).
// Estimate the delivered velocity after the capped kick, including existing
// ball motion. Reject passes that cannot reach or drift out of the chosen lane.
pass_launch(D, A, V) :- pass_arrival(End) & kick_solution(D, A, End, P, KA)
    & kick_model(Rate, Decay, _) & known_ball_velocity(VX, VY)
    & R = A * math.pi / 180 & K = (KA - A) * math.pi / 180
    & V = VX * math.cos(R) + VY * math.sin(R) + Rate * P * math.cos(K)
    & Lateral = 0 - VX * math.sin(R) + VY * math.cos(R) + Rate * P * math.sin(K)
    & math.abs(Lateral) <= 0.25 & V > (D + 1) * (1 - Decay).
pass_intercepted(D, A, V) :- obstacle(OD, OA, Margin) & kick_model(_, Decay, _)
    & R = (OA - A) * math.pi / 180 & Along = OD * math.cos(R)
    & Along > 0 & Along <= D & Across = math.abs(OD * math.sin(R))
    & Remaining = 1 - Along * (1 - Decay) / V & Remaining > 0
    & Time = math.log(Remaining) / math.log(Decay)
    & Across <= 1 + Margin + 0.8 * math.max(0, Time - 1).
pass_delivery_safe(D, A) :- pass_launch(D, A, V) & not pass_intercepted(D, A, V).

// A short lead compensates for a receiver already running into space.
lead_pass(N, D, A, TD, TA) :- teammate_velocity(N, VX, VY)
    & Speed = math.sqrt(VX * VX + VY * VY) & Speed > 0.15 & Speed <= 1.2
    & Time = math.min(3, 2.5 / Speed) & R = A * math.pi / 180
    & X = D * math.cos(R) + VX * Time & Y = D * math.sin(R) + VY * Time
    & polar(X, Y, TD, TA) & TD <= 38 & inside_receiver(TD, TA)
    & restart_exit(TD, TA) & pass_delivery_safe(TD, TA)
    & not pass_blocked(TD, TA) & not receiver_marked(TD, TA).
pass_aim(N, D, A, TD, TA) :- lead_pass(N, D, A, TD, TA).
pass_aim(N, D, A, D, A) :- not lead_pass(N, D, A, _, _).
+!pass : pass_target(N, D, A) & pass_aim(N, D, A, TD, TA) & pass_arrival(End) & kick_solution(TD, TA, End, P, KA) & tick(T)
    <- pass_ball(N, P, KA);
       -+last_kick(T); -+released(T); +passed_this_frame.
+!strike(P, A) : tick(T) <- kick(P, A); -+last_kick(T).

// Short controlled touches into free space, never an unobserved full-power
// clearance. Sideways escapes are useful when the forward lane is contested.
escape_angle(A) :- forward_axis(X, Y) & bearing(X, Y, A).
escape_angle(A) :- forward_axis(X, Y) & bearing(X, Y, B) & C = B + 60 & norm(C, A).
escape_angle(A) :- forward_axis(X, Y) & bearing(X, Y, B) & C = B - 60 & norm(C, A).
inside_touch(A) :- inside_travel(6, A).
inside_travel(_, _) :- not field_position(_, _).
inside_travel(D, A) :- field_position(X, Y) & forward_axis(UX, UY)
    & R = A * math.pi / 180
    & TX = X + D * (math.cos(R) * UX + math.sin(R) * UY)
    & TY = Y + D * (0 - math.cos(R) * UY + math.sin(R) * UX)
    & TX > -50 & TX < 50 & math.abs(TY) < 31.
safe_touch(A) :- escape_angle(A) & not pass_blocked(7, A) & inside_touch(A).
// Choose the largest usable push, limited by pressure, opponents and touchline.
carry_distance(16) :- not close_pressure.
carry_distance(10) :- not close_pressure.
carry_distance(5) :- not close_pressure.
carry_distance(2).
carry_target(D, A) :- carry_distance(D) & escape_angle(A)
    & Margin = D + 3 & not lane_blocked(Margin, A, 2.5) & inside_travel(Margin, A).
// Repeated controlled touches in one spot indicate a contested-ball loop.
// Only measured positions count; old sequences expire after a brief gap.
contested_loop :- play_mode(play_on) & close_pressure & carry_run(X, Y, Count, Last)
    & Count >= 3 & tick(T) & T - Last <= 12 & field_position(PX, PY)
    & (PX-X)**2 + (PY-Y)**2 < 4.
breakout_offset(90) :- player_number(N) & N - 2 * math.floor(N / 2) = 1.
breakout_offset(-90) :- player_number(N) & N - 2 * math.floor(N / 2) = 0.
breakout_offset(-90).
breakout_offset(90).
breakout_offset(120).
breakout_offset(-120).
breakout_offset(180).
breakout_target(A) :- forward_axis(X, Y) & bearing(X, Y, Forward)
    & breakout_offset(Offset) & Raw = Forward + Offset & norm(Raw, A)
    & inside_travel(22, A) & not lane_blocked(21, A, 1.2).
+!carry : contested_loop & breakout_target(A) & player_number(N)
    & End = 0.4 + N * 0.04 & kick_solution(8, A, End, P, KA)
    <- !strike(P, KA); .abolish(carry_run(_, _, _, _)).
+!carry : carry_target(D, A) & kick_solution(D, A, 0.18, P, KA)
    <- !strike(P, KA); !note_carry.
+!note_carry : close_pressure & field_position(PX, PY) & tick(T) & carry_run(X, Y, Count, Last)
    & T - Last <= 12 & (PX-X)**2 + (PY-Y)**2 < 4
    <- Next = Count + 1; .abolish(carry_run(_, _, _, _)); +carry_run(X, Y, Next, T).
+!note_carry : close_pressure & field_position(X, Y) & tick(T)
    <- .abolish(carry_run(_, _, _, _)); +carry_run(X, Y, 1, T).
+!note_carry <- .abolish(carry_run(_, _, _, _)).
+!carry <- !search.

// A tackle locks movement for several cycles. Use it only for a high-probability
// close contest outside kicking reach, with a server-reported available tackle.
tackle_chance(P) :- ball(D, A) & math.abs(A) <= 35 & tackle_shape(L, W, E)
    & R = A * math.pi / 180 & X = D * math.cos(R) & Y = math.abs(D * math.sin(R))
    & P = 1 - (X / L) ** E - (Y / W) ** E.
can_challenge :- play_mode(play_on) & challenge_priority & tackle_available
    & ball(D, _) & D > 1 & D <= 1.8 & opponent_ball(OD) & OD <= 1.2
    & tackle_chance(P) & P >= 0.7.

// ---------- Each visual frame ----------

// Place once per stop; positioned is cleared again as soon as the ball is in play.
+tick(_) : positioning & not positioned
    <- !take_position.

+tick(_) : playing
    <- -positioned;
       .abolish(gaze_chosen);
       !update_position;
       !remember_kickoff;
       !adjust_view;
       !play;
       !observe;
       !coordinate.

@take_position
+!take_position : player_number(N) & home(N, X, Y)
    <- move(X, Y);
       .abolish(support_goal(_, _, _));
       -+last_x(X);
       +positioned.

+!update_position : field_position(X, _)
    <- -+last_x(X).
+!update_position : seen_x(X)
    <- -+last_x(X).
// No goal seen yet and never placed: assume we are at our home position.
+!update_position : not last_x(_) & player_number(N) & home(N, X, _)
    <- +last_x(X).
+!update_position
    <- true.

+!remember_kickoff : own_restart & kickoff_mode & tick(T) <- -+kickoff_setup(T).
+!remember_kickoff : not play_mode(play_on) <- .abolish(kickoff_setup(_)).
+!remember_kickoff <- true.

// Hand the frame to the goal of this player's role.
// Restarts and referee pauses must never enter the ordinary dribble policy.
+!play : tackle_locked <- true.
+!play : restart_touch_blocked & my_role(goalie) <- !guard_goal.
+!play : restart_touch_blocked <- !support.
+!play : own_restart <- !restart_play.
+!play : not play_mode(play_on) <- !wait_restart.
// A missing radio grant means hold and look, not run back to a support point.
+!play : not my_role(goalie) & not lease_owner(_) & not local_ball_priority & not kickoff_reception <- !watch_ball.
+!play : my_role(goalie)   <- !keep_goal.
+!play : my_role(defender) <- !defend.
+!play : my_role(attacker) <- !attack.

// ---------- Skills shared by all roles ----------

// Lead a moving ball only with fresh motion observations. Close control and
// restarts retain the measured ball target; prediction never permits a kick.
chase_point(D, A) :- play_mode(play_on) & ball(BD, _) & BD > 4 & intercept_point(D, A).
chase_point(D, A) :- tracked_ball(D, A) & not predictive_chase.
predictive_chase :- play_mode(play_on) & ball(D, _) & D > 4 & intercept_point(_, _).

// Directional acceleration avoids turn-dash-turn loops around nearby balls.
// Brake velocity pointing away from a newly selected target before turning.
+!go_to_ball : chase_point(_, A) & brake_direction(A, B) <- dash(100, B).
// A missed reception is an interception task, not a turn-search-turn cycle.
+!go_to_ball : receiving_pass & chase_point(D, A) & D > 0 & D <= 12 <- dash(100, A).
+!go_to_ball : chase_point(D, A) & D > 4 & math.abs(A) > 35 <- turn(A).
+!go_to_ball : chase_point(_, A) & math.abs(A) > 100 <- turn(A).
+!go_to_ball : chase_point(D, A) & D > 0 <- dash(100, A).
+!go_to_ball <- !search.

brake_direction(A, B) :- self_velocity(VX, VY) & R = A * math.pi / 180
    & Toward = VX * math.cos(R) + VY * math.sin(R) & Toward < -0.12
    & bearing(0 - VX, 0 - VY, B).

// Keep vision broad for passing/localisation. Once positioned, switch to fast
// close-range vision while chasing or protecting the goal, then widen again.
+!adjust_view : receiving_pass <- view(normal).
+!adjust_view : my_role(goalie) & ball(D, A) & D <= 18 & math.abs(A) <= 18
    & position_age(P) & P <= 1 & heading_age(H) & H <= 3 <- view(narrow).
+!adjust_view : not my_role(goalie) & should_chase & ball(D, A) & D > 1 & D <= 8 & math.abs(A) <= 18
    & field_position(_, _) <- view(narrow).
+!adjust_view <- view(normal).

+!shoot : shot_target(_, A) & math.abs(A) > 60 <- turn(A).
+!shoot : shot_target(_, A) <- !strike(100, A).

// Emergency clearance only from a localised defensive third, under pressure,
// with no safe receiver. Check the full travel margin, not just a short touch.
clearance_angle(A) :- field_position(X, _) & X < -30 & under_pressure
    & escape_angle(A) & not lane_blocked(30, A, 3) & inside_travel(32, A).
+!relieve_pressure : clearance_angle(A) & kick_solution(30, A, 0.7, P, KA) & tick(T)
    <- !strike(P, KA); -+released(T).
+!relieve_pressure <- !carry.

// Return to the role's home point when localised, rather than turning in
// repeated circles looking for an own-goal object behind our body.
+!go_back : player_number(N) & home(N, X, Y) & field_target(X, Y, D, A)
    <- !run_support(D, A).
// Otherwise use the visible own goal, or a paced search.
+!go_back : own_goal(_, A) & math.abs(A) > 10
    <- turn(A).
+!go_back : own_goal(_, _)
    <- dash(60).
+!go_back <- !search.

// Stand still and keep the ball in front, or look for it.
// Watching need not interrupt locomotion with a full-body turn.
+!watch_ball : neck_ready & tracked_ball(_, A) & math.abs(A) <= 110 <- true.
+!watch_ball : facing_ball
    <- true.
+!watch_ball : tracked_ball(_, A) & math.abs(A) > 12 <- turn(A).
+!watch_ball : tracked_ball(_, _) <- true.
+!watch_ball <- !search.

// Observation is independent of the one-body-action budget. Look is a desired
// body-relative gaze; Java converts it to a neck increment after any body turn.
+!observe : gaze_chosen <- true.
+!observe : neck_ready & ball(_, A) <- .abolish(search_epoch(_)); look(A).
+!observe : neck_ready & tracked_ball(_, A) <- look(A).
+!observe : neck_ready & last_ball_direction(A, Age) & Age <= 6 <- look(A).
+!observe <- true.

// First inspect the recent trajectory, then scan left/right with the neck.
// Only after a complete local sweep do we change the body's search sector.
+!search : neck_ready & last_ball_direction(A, Age) & Age <= 6 & math.abs(A) <= 110 <- true.
+!search : neck_ready & last_ball_direction(A, Age) & Age <= 6 <- turn(A).
// A visible ball at our feet means search for an outlet, not search for ball.
+!search : can_kick & neck_ready <- !sweep_outlets.
+!search : neck_ready & not last_ball_direction(_, _) <- !sweep_outlets.
+!sweep_outlets : not search_epoch(_) & tick(T)
    <- +search_epoch(T); +gaze_chosen; look(70).
+!sweep_outlets : search_epoch(Start) & tick(T) & T - Start < 4
    <- +gaze_chosen; look(70).
+!sweep_outlets : search_epoch(Start) & tick(T) & T - Start < 9
    <- +gaze_chosen; look(-70).
+!sweep_outlets : tick(T)
    <- -+search_epoch(T); +gaze_chosen; turn(100); look(100).
// Without fresh head feedback, retain the bounded body-only search.
// Search the last predicted direction before starting a generic scan. After
// three cycles it is only an orientation hint, never a blind chase or kick.
+!search : receiving_pass & last_ball_direction(A, Age) & Age <= 6 & math.abs(A) > 12 <- turn(A).
+!search : receiving_pass & last_ball_direction(_, Age) & Age <= 6 <- true.
// A brief lost observation is not a reason for a full-body spin every frame.
+!search : last_scan(T) & tick(Now) & Now - T < 3 <- true.
+!search : tick(T) <- turn(40); -+last_scan(T).
