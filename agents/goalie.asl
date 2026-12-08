// A registered goalkeeper: catch first, intercept the projected path, cover goal.
near_goal_line :- last_x(X) & X <= -45.
may_leave_goal :- last_x(X) & X <= -35.
// Margin inside the penalty area; never catch using the old rough X estimate.
safe_catch_area :- position_age(P) & P <= 1 & heading_age(H) & H <= 3 & field_position(X, Y) & X >= -51.5 & X <= -37 & math.abs(Y) <= 18.
can_catch :- is_goalie & play_mode(play_on) & catch_available & safe_catch_area
             & ball(D, _) & catch_range(L) & D <= L.

// Conservative reach bound for rolling balls inside our penalty area.
// Do not chase a teammate's controlled ball or sprint out after a wide ball.
slow_save(T, D, A, X, Y) :- observed_ball_speed(S) & S <= 1.0
    & keeper_sample(T, D, A, X, Y) & D <= 0.5 * T + 0.8
    & X >= -51.5 & X <= -38 & math.abs(Y) <= 12
    & not teammate_controls_ball.
teammate_controls_ball :- teammate_ball(N, D) & N > 1 & D <= 1.0.
earlier_save(T) :- slow_save(Earlier, _, _, _, _) & Earlier < T.

// A distribution/search marker must never suppress a new legal save. The
// server play mode and catch cooldown, not keeper_wait, govern catch legality.
+!keep_goal : can_catch & ball(_, A) & tick(T)
    <- catch_ball(A); -+keeper_wait(T).
+!keep_goal : can_kick & released_ball & not incoming_save <- !watch_ball.
+!keep_goal : can_kick
    <- !distribute.
+!keep_goal : keeper_wait(_) & not can_kick
    <- .abolish(keeper_wait(_)); !keep_goal.
// Meet a slow ball at the earliest conservatively reachable point, instead
// of waiting on x=-50 for it to pass beside us.
+!keep_goal : slow_save(T, D, A, X, Y) & not earlier_save(T) & tick(Now)
    <- .abolish(save_target(_, _, _)); +save_target(X, Y, Now); !intercept_at(D, A).
// Last-resort foot block just beyond catch reach, with a high estimated chance.
+!keep_goal : tackle_available & ball(D, _) & D > 1 & D <= 1.8
    & goal_crossing(T, _) & T <= 1.5 & tackle_chance(P) & P >= 0.7
    <- tackle(100).
// Briefly lost shots retain their interception destination. Do not rotate to
// search or return home while the last observed shot is still arriving.
+!keep_goal : not ball(_, _) & save_target(X, Y, Seen) & tick(Now) & Now - Seen <= 3
    <- !resume_save(X, Y).
+!keep_goal : not ball(_, _) & ball_track(D, A, Age) & Age <= 3 & D <= 6
    <- !intercept_at(D, A).
+!keep_goal : not ball(_, _) & ball_memory(D, A, Age) & Age <= 3 & D <= 12
    <- !intercept_at(D, A).
// Move to the projected crossing BEFORE the shot reaches catching distance.
+!keep_goal : goal_crossing(T, Y) & T <= 12 & math.abs(Y) <= 8
    & Target = math.max(-6.9, math.min(6.9, Y)) & field_target(-50, Target, D, A) & tick(Now)
    <- .abolish(save_target(_, _, _)); +save_target(-50, Target, Now); !intercept_at(D, A).
+!keep_goal : ball_motion(R, _) & R < -0.5 & ball_path(T, D, A) & T > 0 & D <= 12
    <- !intercept_at(D, A).
+!keep_goal : ball_near(6) <- !intercept.
+!keep_goal : ball_near(12) & own_goal(GD, _) & GD <= 18 <- !intercept.
+!keep_goal : ball_near(12) & may_leave_goal <- !intercept.
// Track the angle from ball to goal centre, rather than a fixed fraction of Y.
+!keep_goal : tracked_ball_field(BX, BY) & BX > -50
    & Depth = math.max(3, BX + 52.5) & Y = math.max(-5.8, math.min(5.8, BY * 3.5 / Depth))
    & field_target(-49, Y, D, A) <- !cover_goal(D, A).
// A keeper outside the central cover position must recover even when its X
// already counts as near the goal line. Lateral displacement matters too.
+!keep_goal : field_target(-49, 0, D, A) & D > 1.2 <- !intercept_at(D, A).
+!keep_goal : not near_goal_line
    <- !go_back.
+!keep_goal
    <- !watch_ball.

+!cover_goal(D, A) : D <= 0.5 <- !watch_ball.
// Body alignment is allowed only during quiet positioning, with the ball far
// away. Emergency interception never spends its body action on turn.
+!cover_goal(D, A) : D > 2 & math.abs(A) > 75 & ball(BD, _) & BD > 18
    & not imminent_shot <- turn(A).
+!cover_goal(D, A) <- !intercept_at(D, A).
+!intercept : ball(D, A) <- !intercept_at(D, A).
+!intercept_at(D, A) : D <= 0.25 <- dash(0).
imminent_shot :- goal_crossing(T, _) & T <= 6.
// Small corrections need proportional acceleration, not repeated full-power
// lunges through a nearby target. Emergency travel still uses full power.
+!intercept_at(D, A) : D < 1.1 <- P = math.max(20, D * 90); dash(P, A).
+!intercept_at(D, A) <- dash(100, A).

+!resume_save(X, Y) : field_target(X, Y, D, A) <- !intercept_at(D, A).
// Without a reliable pose, hold for this bounded window instead of guessing a
// movement direction or spinning. A new visible ball always takes precedence.
+!resume_save(_, _) <- true.

// Scan with the ball instead of blindly booting it away. A visible, unmarked
// outlet takes priority. After two seconds, a verified safe short touch is
// permitted; without an observed safe direction keep scanning.
+!distribute : not kick_ready <- !watch_ball.
+!distribute : pass_target(_, _, _) <- !pass; .abolish(keeper_wait(_)).
// During catch cooldown, a rolling threat at our feet must not spend twenty
// cycles searching for an outlet. Pass first, otherwise clear a verified lane.
+!distribute : incoming_save & escape_angle(A) & inside_travel(16, A)
    & not lane_blocked(15, A, 2.5) & kick_solution(12, A, 0.6, P, KA) & tick(T)
    <- !strike(P, KA); -+released(T); .abolish(keeper_wait(_)).
+!distribute : not keeper_wait(_) & tick(T) <- +keeper_wait(T); !search.
+!distribute : keeper_wait(T) & tick(Now) & Now - T >= 20 & field_position(_, _) & safe_touch(A)
    <- !strike(12, A); -+released(Now); .abolish(keeper_wait(_)).
+!distribute <- !search.

incoming_save :- ball_motion(R, _) & R < -0.1.
incoming_save :- goal_crossing(T, _) & T <= 6.

// A restart second-touch restriction forbids contact, not locomotion. Recover
// the goal while waiting for confirmed other-player contact; never kick/catch
// merely because the ball has returned or a timeout elapsed.
+!guard_goal : tracked_ball_field(BX, BY) & BX > -50
    & Depth = math.max(3, BX + 52.5) & Y = math.max(-5.8, math.min(5.8, BY * 3.5 / Depth))
    & field_target(-49, Y, D, A) <- !intercept_at(D, A).
+!guard_goal : field_target(-49, 0, D, A) <- !intercept_at(D, A).
+!guard_goal <- !watch_ball.
