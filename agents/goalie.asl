// Goalie (player 1): stays near the goal, clears balls that come close.

near_goal_line :- last_x(X) & X <= -45.
may_leave_goal :- last_x(X) & X <= -35.

+!keep_goal : can_kick
    <- !clear.

+!keep_goal : ball_near(12) & may_leave_goal
    <- !go_to_ball.

+!keep_goal : not near_goal_line
    <- !go_back.

+!keep_goal
    <- !watch_ball.
