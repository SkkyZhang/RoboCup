// Attackers (players 4 and 5): chase the ball, dribble, shoot when close.

+!attack : can_kick & in_shoot_range
    <- !shoot.

// Too far to score: small kick toward the goal, then chase again.
+!attack : can_kick & goal(_, A)
    <- kick(30, A).

+!attack : can_kick
    <- turn(40).

+!attack : ball(_, _)
    <- !go_to_ball.

+!attack
    <- turn(40).
