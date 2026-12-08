// Defenders (players 2 and 3): coordinate with teammates, shift to receive when
// another player is better placed for the ball, and press/contain dynamically.

too_far_forward :- posture(press) & last_x(X) & X > -4.
too_far_forward :- not posture(press) & last_x(X) & X > -10.

+!defend : can_kick & teammate(D, A) & not teammate_blocked(D, A)
    <- kick(65, A).

+!defend : can_kick
    <- !clear.

// Another teammate is closer to the ball: position to receive a pass/outlet
+!defend : better_ball_teammate(D, A) & not too_far_forward
    <- !position_to_receive(D, A).

// +!defend : ball_near(15) & not too_far_forward & not ball_blocked
+!defend : ball_near(15) & not too_far_forward & not better_ball_teammate(_, _)
    <- !go_to_ball.

+!defend : ball_near(15) & not too_far_forward & better_ball_teammate(D, A)
    <- !position_to_receive(D, A).

+!defend : too_far_forward
    <- !go_back.

+!defend
    <- !watch_ball.
