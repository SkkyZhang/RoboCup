// Restart ownership comes from the referee, never the chase lease alone.
restart_mode(kick_off_l, l). restart_mode(kick_off_r, r).
restart_mode(free_kick_l, l). restart_mode(free_kick_r, r).
restart_mode(indirect_free_kick_l, l). restart_mode(indirect_free_kick_r, r).
restart_mode(kick_in_l, l). restart_mode(kick_in_r, r).
restart_mode(corner_kick_l, l). restart_mode(corner_kick_r, r).
restart_mode(goal_kick_l, l). restart_mode(goal_kick_r, r).
restart_mode(goalie_catch_ball_l, l). restart_mode(goalie_catch_ball_r, r).
own_restart :- play_mode(M) & side(S) & restart_mode(M, S).
opponent_restart :- play_mode(M) & side(S) & restart_mode(M, Other) & S \== Other.
keeper_restart :- play_mode(goal_kick_l) & side(l).
keeper_restart :- play_mode(goal_kick_r) & side(r).
keeper_restart :- play_mode(goalie_catch_ball_l) & side(l).
keeper_restart :- play_mode(goalie_catch_ball_r) & side(r).

// Kick-off is a rehearsed team restart, independent of a loose-ball lease.
+!restart_play : kickoff_mode & player_number(4) <- !take_kickoff.
+!restart_play : kickoff_mode <- !restart_support.
+!restart_play : my_role(goalie) & keeper_restart <- !take_restart.
+!restart_play : my_role(goalie) & can_kick <- !take_restart.
+!restart_play : my_role(goalie) <- !watch_ball.
+!restart_play : keeper_restart <- !restart_support.
+!restart_play : should_chase <- !take_restart.
+!restart_play <- !restart_support.

// Pass first. With no visible safe receiver, look around. After a short wait,
// release into verified infield space using distance-based pace, not power 12.
// This is a release, never a dribble: Java keeps the taker blocked afterwards.
+!take_restart : can_kick & pass_target(_, _, _) & kick_ready <- !pass.
+!take_restart : can_kick & tick(T) & restart_epoch(Start) & T - Start >= 20
    & field_position(_, _) & restart_outlet(D, A) & kick_solution(D, A, 0.55, P, KA) & player_number(Me)
    & outlet_receiver(N, D, A) & pass_delivery_safe(D, A) & kick_ready
    <- restart_ball(N, P, KA); -+last_kick(T); -+released(T); +passed_this_frame.
+!take_restart : can_kick <- !search.
+!take_restart : ball(_, _) <- !go_to_ball.
+!take_restart <- !search.
// A space pass requires a real, recent receiver near its destination.
// Never announce a hardcoded receiver on the other side of the pitch.
outlet_receiver(N, D, A) :- pass_receiver(N, RD, RA) & field_player(N) & player_number(Me) & N \== Me
    & not recent_sender(N) & onside_receiver(RD, RA) & not receiver_marked(RD, RA)
    & R = (RA - A) * math.pi / 180
    & Gap = math.sqrt(D * D + RD * RD - 2 * D * RD * math.cos(R)) & Gap <= 3.

// Opponents withdraw beyond the standard 9.15 m exclusion circle. During
// fault/offside pauses everyone waits instead of trying to take the ball.
+!wait_restart : opponent_restart & not my_role(goalie) & ball(D, A) & D < 10
    <- B = A + 180; ?norm(B, Away); !retreat_restart(Away).
+!wait_restart <- !watch_ball.
// Direct backward/sideways acceleration avoids turning away, losing sight,
// then turning back toward the ball on the next frame.
+!retreat_restart(A) <- dash(60, A).

// All coordinates are in the team's attacking frame, on either side.
kickoff_mode :- play_mode(kick_off_l).
kickoff_mode :- play_mode(kick_off_r).
kickoff_station(1, -50, 0).
kickoff_station(2, -12, -10).
kickoff_station(3, -12, 10).
kickoff_station(5, -6, 18).
+!restart_support : kickoff_mode & player_number(N) & kickoff_station(N, X, Y)
    & field_target(X, Y, D, A) <- !run_support(D, A).
+!restart_support : kickoff_mode <- !watch_ball.
// Corner receivers spread inside the pitch instead of using open-play
// forward offsets that collapse against the end line.
+!restart_support : corner_mode & player_number(N) & corner_station(N, X, Offset)
    & tracked_ball_field(_, BY) & corner_sign(BY, Sign) & Y = Sign * Offset
    & field_target(X, Y, D, A) <- !run_support(D, A).
+!restart_support <- !support.

// Prefer the nearest safe defender behind the ball; number breaks ties.
// No blind forward outlet: wait for a visible defender and a clear corridor.
kickoff_option(N, D, A) :- pass_option(N, D, A) & role(N, defender)
    & forward_axis(UX, UY) & R = A * math.pi / 180
    & Progress = D * (math.cos(R) * UX + math.sin(R) * UY) & Progress < -2.
better_kickoff(N, D) :- kickoff_option(M, MD, _) & MD < D - 0.25.
better_kickoff(N, D) :- kickoff_option(M, MD, _) & math.abs(MD - D) <= 0.25 & M < N.
+!take_kickoff : can_kick & kickoff_option(N, D, A) & not better_kickoff(N, D)
    & kick_ready & kick_solution(D, A, 0.7, P, KA) & tick(T)
    <- restart_ball(N, P, KA); -+last_kick(T); -+released(T); +passed_this_frame.
+!take_kickoff : can_kick <- !search.
+!take_kickoff : ball(_, _) <- !go_to_ball.
+!take_kickoff <- !search.

// A short setup memory enables only the announced receiver to meet the pass
// immediately after play_on, even before the next radio lease arrives.
kickoff_reception :- play_mode(play_on) & kickoff_setup(Start) & tick(T) & T - Start <= 18
    & pass_request(4, N, Sent) & T - Sent <= 18 & Sent >= Start - 1
    & player_number(N) & not released_ball & not restart_touch_blocked
    & not keeper_has_ball & not better_local.

restart_distance(25) :- goal_kick_mode.
restart_distance(12). restart_distance(6).
corner_mode :- play_mode(corner_kick_l).
corner_mode :- play_mode(corner_kick_r).
corner_sign(Y, 1) :- Y >= 0.
corner_sign(Y, -1) :- Y < 0.
corner_station(2, 22, 8).
corner_station(3, 22, -8).
corner_station(4, 36, 18).
corner_station(5, 36, 18).
// Retreat from the end line and touchline, rather than aim further forward.
corner_outlet(34, 18). corner_outlet(26, 22). corner_outlet(32, 6).
restart_outlet(D, A) :- corner_mode & field_position(_, PY) & corner_sign(PY, Sign)
    & corner_outlet(X, Offset) & Y = Sign * Offset & field_target(X, Y, D, A)
    & D >= 6 & D <= 38 & Margin = D + 3
    & not lane_blocked(Margin, A, 2.5) & inside_travel(Margin, A).
restart_outlet(D, A) :- not corner_mode & restart_distance(D) & escape_angle(A) & Margin = D + 3
    & not lane_blocked(Margin, A, 2.5) & inside_travel(Margin, A) & restart_exit(D, A).

// Server 14 keeps goal_kick active until the ball leaves the penalty area.
// An inside-area pass can stop there and strand all players in restart mode.
goal_kick_mode :- play_mode(goal_kick_l).
goal_kick_mode :- play_mode(goal_kick_r).
restart_exit(D, A) :- not goal_kick_mode.
restart_exit(D, A) :- goal_kick_mode & field_position(PX, PY) & attack_axis(UX, UY)
    & R = A * math.pi / 180 & X = PX + D * (math.cos(R) * UX + math.sin(R) * UY)
    & Y = PY + D * (0 - math.cos(R) * UY + math.sin(R) * UX) & outside_own_penalty(X, Y).
outside_own_penalty(X, Y) :- X >= -34.5.
outside_own_penalty(X, Y) :- math.abs(Y) >= 21.7.
