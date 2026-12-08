// Attackers (players 4 and 5): shoot or pass/dribble when ball is kickable,
// otherwise always chase the ball when visible.

+!attack : can_kick & in_shoot_range & goal(_, A) & not goal_blocked
    <- !shoot.

+!attack : can_kick
    <- !pass_or_shoot.

+!attack : ball(_, _)
    <- !go_to_ball.

+!attack
    <- turn(40).