// Shared part of the team: roles, kick-off positions, common rules and skills.
// Percepts: tick(T), player_number(N), side(l|r), play_mode(Mode),
//           ball(D, A), goal(D, A) = opponent goal, own_goal(D, A).
// D is distance in metres, A is direction in degrees relative to the body.

{ include("goalie.asl") }
{ include("defender.asl") }
{ include("attacker.asl") }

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
in_shoot_range :- goal(D, _) & D <= 25.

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

// ---------- Each visual frame ----------

// Place once per stop; positioned is cleared again as soon as the ball is in play.
+tick(_) : positioning & not positioned
    <- !take_position.

+tick(_) : playing
    <- -positioned;
       !update_position;
       !play.

@take_position
+!take_position : player_number(N) & home(N, X, Y)
    <- move(X, Y);
       -+last_x(X);
       +positioned.

+!update_position : seen_x(X)
    <- -+last_x(X).
// No goal seen yet and never placed: assume we are at our home position.
+!update_position : not last_x(_) & player_number(N) & home(N, X, _)
    <- +last_x(X).
+!update_position
    <- true.

// Hand the frame to the goal of this player's role.
+!play : my_role(goalie)   <- !keep_goal.
+!play : my_role(defender) <- !defend.
+!play : my_role(attacker) <- !attack.

// ---------- Skills shared by all roles ----------

+!go_to_ball : ball(_, A) & not facing_ball
    <- turn(A).
+!go_to_ball : facing_ball
    <- dash(80).

+!shoot : goal(_, A)
    <- kick(100, A).

// Kick the ball away from our goal, or at the opponent goal, or just forward.
+!clear : away_from_own_goal(B)
    <- kick(100, B).
+!clear : goal(_, A)
    <- kick(100, A).
+!clear
    <- kick(60, 0).

// Walk back toward our own goal; look around if it is not in view.
+!go_back : own_goal(_, A) & math.abs(A) > 10
    <- turn(A).
+!go_back : own_goal(_, _)
    <- dash(60).
+!go_back
    <- turn(60).

// Stand still and keep the ball in front, or look for it.
+!watch_ball : facing_ball
    <- true.
+!watch_ball : ball(_, A)
    <- turn(A).
+!watch_ball
    <- turn(40).
