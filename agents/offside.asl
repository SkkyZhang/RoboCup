// A partial defensive line is a conservative lower bound, not permission to
// advance when defenders disappear. All X coordinates face our attacking goal.
restart_offside_exempt :- play_mode(kick_in_l).
restart_offside_exempt :- play_mode(kick_in_r).
restart_offside_exempt :- play_mode(corner_kick_l).
restart_offside_exempt :- play_mode(corner_kick_r).
restart_offside_exempt :- play_mode(goal_kick_l).
restart_offside_exempt :- play_mode(goal_kick_r).

safe_offside_line(L) :- tracked_ball_field(BX, _) & opponent_line(OX)
    & L = math.max(-0.5, math.max(BX - 0.2, OX - 1.5)).
safe_offside_line(L) :- tracked_ball_field(BX, _) & not opponent_line(_)
    & L = math.max(-0.5, BX - 0.2).
receiver_field_x(D, A, X) :- field_position(PX, _) & attack_axis(UX, UY)
    & R = A * math.pi / 180 & X = PX + D * (math.cos(R) * UX + math.sin(R) * UY).
onside_receiver(D, A) :- restart_offside_exempt.
// The bundled referee places all non-takers in their own half at kickoff.
onside_receiver(D, A) :- kickoff_mode.
onside_receiver(D, A) :- receiver_field_x(D, A, X) & X <= -0.5.
onside_receiver(D, A) :- receiver_field_x(D, A, X) & safe_offside_line(L) & X <= L.
// Without a field fix, use a goal-oriented forward projection. Behind-ball
// outlets remain available; forward passes need TWO distinct visible opponents
// beyond the receiver. Missing evidence is not an open attacking lane.
forward_projection(D, A, X) :- forward_axis(UX, UY) & R = A * math.pi / 180
    & X = D * (math.cos(R) * UX + math.sin(R) * UY).
onside_receiver(D, A) :- not field_position(_, _) & ball(BD, BA)
    & forward_projection(D, A, X) & forward_projection(BD, BA, BX) & X <= BX - 0.2.
onside_receiver(D, A) :- not field_position(_, _) & forward_projection(D, A, X)
    & opponent(D1, A1) & opponent(D2, A2) & distinct_observation(D1, A1, D2, A2)
    & forward_projection(D1, A1, X1) & forward_projection(D2, A2, X2)
    & X + 1.5 <= X1 & X + 1.5 <= X2.
distinct_observation(D1, A1, D2, A2) :- D1 \== D2.
distinct_observation(D1, A1, D2, A2) :- A1 \== A2.
