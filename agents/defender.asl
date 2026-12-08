// Defenders keep their shape unless explicitly assigned to recover the ball.

too_far_forward :- last_x(X) & X > -10.

+!defend : can_play_ball & not kick_ready <- !watch_ball.

+!defend : can_play_ball & in_shoot_range <- !shoot.

+!defend : can_play_ball & pass_target(_, _, _)
    <- !pass.

+!defend : can_play_ball
    <- !relieve_pressure.

+!defend : can_challenge <- tackle(100).
// A captain assignment overrides the home-position boundary. Otherwise a
// defender reaches x=-10, retreats, and repeats while nobody recovers the ball.
+!defend : should_chase <- !go_to_ball.

// With our teammate on the ball, shift the rear support triangle as it moves.
+!defend : not should_chase & ball(_, _)
    <- !support.

+!defend : too_far_forward
    <- !go_back.

+!defend
    <- !watch_ball.
