// Width and depth around the ball, inspired by FIFA pass-and-move coaching.
// Policy offsets are metres in the team's attacking frame. Keep a safety
// distance to the carrier; only the lease owner approaches the ball itself.
support_offset(2, -10, -9).
support_offset(3, -10,  9).
support_offset(4,  24, -10).
support_offset(5,  24,  10).

// Pure angle conversion, including all quadrants (Jason has atan, not atan2).
bearing(X, Y, A) :- X > 0.001 & A = math.atan(Y / X) * 180 / math.pi.
bearing(X, Y, A) :- X < -0.001 & Y >= 0 & A = math.atan(Y / X) * 180 / math.pi + 180.
bearing(X, Y, A) :- X < -0.001 & Y < 0 & A = math.atan(Y / X) * 180 / math.pi - 180.
bearing(X, Y, 90) :- math.abs(X) <= 0.001 & Y >= 0.
bearing(X, Y, -90) :- math.abs(X) <= 0.001 & Y < 0.
polar(X, Y, D, A) :- D = math.sqrt(X * X + Y * Y) & bearing(X, Y, A).

// Prefer landmark-based orientation. With only one goal, its bearing is an
// approximation; do not pretend to know an exact field position.
forward_axis(UX, UY) :- attack_axis(UX, UY).
forward_axis(UX, UY) :- not attack_axis(_, _) & goal(_, A)
                       & R = A * math.pi / 180 & UX = math.cos(R) & UY = math.sin(R).
forward_axis(UX, UY) :- not attack_axis(_, _) & not goal(_, _) & own_goal(_, A)
                       & R = (A + 180) * math.pi / 180 & UX = math.cos(R) & UY = math.sin(R).

support_point(D, A) :- player_number(N) & support_offset(N, Original, L) & F = math.min(-2, Original)
    & tracked_ball(BD, BA) & forward_axis(UX, UY) & R = BA * math.pi / 180
    & X = BD * math.cos(R) + F * UX - L * UY
    & Y = BD * math.sin(R) + F * UY + L * UX & polar(X, Y, D, A).

// Keep support points inside the pitch when localisation is available.
// Field-point conversion is also used for the goalkeeper's cover position.
field_target(TX, TY, D, A) :- field_position(PX, PY) & attack_axis(UX, UY)
    & DX = TX - PX & DY = TY - PY
    & X = DX * UX - DY * UY & Y = DX * UY + DY * UX & polar(X, Y, D, A).
attacking_destination(TX, TY) :- player_number(N) & support_offset(N, F, L)
    & tracked_ball_field(BX, BY) & support_limit(Limit) & TX = math.max(-48, math.min(Limit, BX + F))
    & TY = math.max(-29, math.min(29, BY + L)).
// When an opponent controls the ball, keep a defensive shape. One lease holder presses;
// the remaining players cover the goal side and central passing lanes.
opponent_controls :- opponent_ball(D) & D <= 1.5.
defensive_shape :- play_mode(play_on) & opponent_controls & not keeper_has_ball.
defense_offset(2, -10, -5).
defense_offset(3, -5, 5).
defense_offset(4, -2, -11).
defense_offset(5, -2, 11).
support_destination(TX, TY) :- defensive_shape & player_number(N) & defense_offset(N, Back, Width)
    & tracked_ball_field(BX, BY) & support_limit(Limit)
    & TX = math.max(-46, math.min(math.min(-3, Limit), BX + Back))
    & TY = math.max(-24, math.min(24, BY * 0.5 + Width)).
// Keep a covering defender behind attacks, except when that defender owns
// the chase lease (the role policy pursues before it calls support).
support_destination(TX, TY) :- not defensive_shape & player_number(2)
    & attacking_destination(X, TY) & TX = math.min(-8, X).
support_destination(TX, TY) :- not defensive_shape & player_number(N) & N \== 2
    & attacking_destination(TX, TY).
support_field_target(D, A) :- support_destination(X, Y) & field_target(X, Y, D, A).

// Two observed opponents give a conservative bound. With no defensive line,
// stay behind the ball or in our half instead of blindly pushing 24 m ahead.
support_limit(L) :- safe_offside_line(Safe) & L = math.min(45, Safe).

// Move radially away: a tangent (old A + L*9) makes a closed orbit around the ball.
+!support : ball(D, A) & D < 3
    & B = A + 180 & norm(B, Away) <- dash(60, Away).
+!support : support_destination(X, Y) & field_target(X, Y, D, A) & tick(T)
    <- .abolish(support_goal(_, _, _)); +support_goal(X, Y, T); !run_support(D, A).
// Continue toward the chosen world waypoint when the ball briefly goes behind
// us. Turning back to find it after every step creates a support/search loop.
+!support : support_goal(X, Y, Seen) & tick(T) & T - Seen <= 30
    & support_limit(Limit) & SafeX = math.min(X, Limit)
    & field_target(SafeX, Y, D, A) <- !run_support(D, A).
+!support : support_goal(X, Y, Seen) & tick(T) & T - Seen <= 30
    & not support_limit(_) & SafeX = math.min(-2, X) & field_target(SafeX, Y, D, A)
    <- !run_support(D, A).
+!support : support_point(D, A) <- !run_support(D, A).
// A body-relative offset moves every time we turn and never converges. Without
// an attacking reference, watch the ball until landmarks establish one.
+!support <- !watch_ball.

+!run_support(D, A) : D <= 1.5 <- !watch_ball.
+!run_support(D, A) : math.abs(A) > 120 <- turn(A).
+!run_support(D, A) <- P = math.min(90, math.max(35, D * 6)); dash(P, A).
