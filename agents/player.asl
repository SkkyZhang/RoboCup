// Shared BDI policy for all five players. Java does not choose soccer tactics.
// Percepts: tick(T), player_number(N), side(l|r), play_mode(Mode),
//           ball(Distance, Direction), goal(Distance, Direction).
// ball/goal beliefs disappear when those objects are no longer visible.

home(1, -40,   0).
home(2, -28, -18).
home(3, -28,  18).
home(4, -12, -10).
home(5, -12,  10).

// Derived beliefs (rules), rather than imperative Java conditions.
can_kick :- ball(D, _) & D <= 1.0.
facing_ball :- ball(_, A) & math.abs(A) <= 10.

// A new visual frame creates a short-lived intention to position or play.
@position
+tick(T) : play_mode(before_kick_off) & not positioned
    <- !take_position.

@play_frame
+tick(T) : not play_mode(before_kick_off) & not play_mode(time_over)
    <- !play.

@take_position
+!take_position : player_number(N) & home(N, X, Y)
    <- move(X, Y); +positioned.

@search_ball
+!play : not ball(_, _)
    <- turn(40).

@face_ball
+!play : ball(D, A) & D > 1.0 & not facing_ball
    <- turn(A).

@approach_ball
+!play : ball(D, _) & D > 1.0 & facing_ball
    <- dash(80).

@shoot
+!play : can_kick & goal(_, A)
    <- kick(100, A).

@find_goal
+!play : can_kick & not goal(_, _)
    <- turn(40).
