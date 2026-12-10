// An open scoring lane takes priority over recycling possession. Aim for
// centre or either side of goal; a keeper at centre must not veto all shots.
+!attack : can_play_ball & not kick_ready <- !watch_ball.
// Allow a short observation window after the single lateral touch. Pressure
// cancels the wait; a second feint is forbidden for sixty cycles.
+!attack : can_play_ball & last_feint(T) & tick(Now) & Now - T < 3 & not under_pressure <- !watch_ball.
+!attack : can_play_ball & feint_target(_, _) <- !feint.
+!attack : can_play_ball & in_shoot_range <- !shoot.
+!attack : can_play_ball & pass_target(_, _, _) <- !pass.
+!attack : can_play_ball <- !relieve_pressure.
+!attack : released_ball <- !support.
+!attack : can_challenge <- tackle(100).
+!attack : should_chase <- !go_to_ball.
+!attack : not should_chase <- !support.
+!attack <- !watch_ball.
