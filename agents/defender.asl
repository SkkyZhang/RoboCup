// Defenders (players 2 and 3): stay in our half, tackle only nearby balls.

too_far_forward :- last_x(X) & X > -10.

+!defend : can_kick
    <- !clear.

+!defend : ball_near(15) & not too_far_forward
    <- !go_to_ball.

+!defend : too_far_forward
    <- !go_back.

+!defend
    <- !watch_ball.
