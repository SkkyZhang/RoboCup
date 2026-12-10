// Player 4 is the radio captain. Exactly one field player owns each short
// chase lease. The next lease is frozen before it begins, then re-announced.
// A missed radio packet causes a pause, not a competing local election.
current_slot(S) :- tick(T) & chase_period(P) & S = math.floor(T / P).
lease_owner(N) :- current_slot(S) & chaser_assignment(S, N).
lease_owner(4) :- current_slot(0) & not chaser_assignment(0, _).
should_chase :- player_number(N) & lease_owner(N) & not yield_to_nearer
    & not keeper_has_ball & not released_ball & not restart_touch_blocked.
should_chase :- nearby_recovery.
should_chase :- kickoff_reception.

eligible_bid(N, D) :- role(N, attacker).
eligible_bid(N, D) :- role(N, defender) & D <= 15.
bid(4, D) :- player_number(4) & ball(D, _).
bid(4, 9999) :- player_number(4) & not ball(_, _).
// Current visible geometry beats an older radio distance.
bid(N, D) :- teammate_ball(N, D) & eligible_bid(N, D).
bid(N, D) :- ball_report(N, D, Seen) & tick(Now) & Now - Seen <= 3
    & eligible_bid(N, D) & not teammate_ball(N, _).
// Coarse, transitive distance buckets followed by number, rather than each
// player comparing a different pair of noisy relative distances.
// Compare estimated arrival cycles when current motion is observed. Radio
// distance remains a fallback; never interpret a distance packet as a time.
chase_cost(N, C) :- bid(N, _) & intercept_time(N, C).
chase_cost(N, C) :- bid(N, D) & not intercept_time(N, _) & C = D / 0.8.
bid_bucket(N, Q) :- chase_cost(N, C) & not restart_taker(N) & Q = math.floor(C / 2.5).
better_bid(N, Q) :- bid_bucket(M, MQ) & MQ < Q.
better_bid(N, Q) :- bid_bucket(M, Q) & M < N.
best_bid(N) :- bid_bucket(N, Q) & not better_bid(N, Q).

+!coordinate : passed_this_frame <- -passed_this_frame.
// Reserve a new slot before spending the captain's sole radio packet on
// feedback. A successful kick must not starve the next receiver's grant.
+!coordinate : player_number(4) & current_slot(S) & Next = S + 1 & not announced(Next, _)
    <- !publish_lease(Next).
+!coordinate : confirmed_touch(T) & not touch_sent(T)
    <- report_touch(T); .abolish(touch_sent(_)); +touch_sent(T).
+!coordinate : player_number(4) & current_slot(S)
    <- Next = S + 1; !publish_lease(Next).
+!coordinate : restart_touch_blocked & player_number(N) & N > 1 & tick(T)
              & T - 4 * math.floor(T / 4) = N - 4 * math.floor(N / 4)
    <- report_ball(999.9).
+!coordinate : player_number(N) & N > 1 & tick(T)
              & T - 4 * math.floor(T / 4) = N - 4 * math.floor(N / 4)
              & ball(D, _)
    <- report_ball(D).
+!coordinate <- true.

+!publish_lease(S) : announced(S, N)
    <- assign_chaser(S, N).
+!publish_lease(S) : own_restart & kickoff_mode & not restart_taker(4)
    <- .abolish(announced(_, _)); +announced(S, 4); .abolish(selected(_)); +selected(4); assign_chaser(S, 4).
// A visible new carrier overrides an old intended recipient, for example after
// a deflection. Do not immediately re-elect the player who just released it.
+!publish_lease(S) : controlled_carrier(N)
    <- .abolish(announced(_, _)); +announced(S, N); .abolish(selected(_)); +selected(N); assign_chaser(S, N).
// A pass asks for the next unfrozen lease, never a competing immediate chase.
+!publish_lease(S) : pass_request(_, N, T) & tick(Now) & Now - T <= 18
    & not obsolete_receiver(N)
    <- .abolish(announced(_, _)); +announced(S, N); .abolish(selected(_)); +selected(N); assign_chaser(S, N).
// Keep a valid current assignment unless another candidate is clearly closer.
// Noisy two-metre buckets must not reverse the runners every three cycles.
+!publish_lease(S) : selected(N) & bid(N, D) & not restart_taker(N)
    & D < 999 & not clearly_better(N, D)
    <- .abolish(announced(_, _)); +announced(S, N); .abolish(selected(_)); +selected(N); assign_chaser(S, N).

// Do not steal possession from the current dribbler.
+!publish_lease(S) : lease_owner(N) & bid(N, D) & not restart_taker(N) & D <= 1.2
    <- .abolish(announced(_, _)); +announced(S, N); .abolish(selected(_)); +selected(N); assign_chaser(S, N).
+!publish_lease(S) : best_bid(N)
    <- .abolish(announced(_, _)); +announced(S, N); .abolish(selected(_)); +selected(N); assign_chaser(S, N).

// No eligible report: wait for an outlet instead of failing the frame.
+!publish_lease(_) <- true.

// A loose ball near a different player is an immediate local recovery, not a
// reason to wait for a distant lease holder. Equal/near-equal contenders keep
// the existing owner; radio still determines the next persistent assignment.
better_local :- ball(D, _) & teammate_ball(_, MD) & MD < D - 0.25.
better_local :- ball(D, _) & player_number(N) & teammate_ball(M, MD)
    & math.abs(MD - D) <= 0.25 & M < N.
recovery_allowed :- play_mode(play_on) & player_number(N) & field_player(N)
    & not keeper_has_ball & not released_ball & not restart_touch_blocked.
nearby_recovery :- recovery_allowed & lease_owner(Owner) & player_number(N) & Owner \== N
    & ball(D, _) & D <= 6 & teammate_ball(Owner, OD) & OD > D + 3
    & not better_local.
yield_to_nearer :- play_mode(play_on) & ball(D, _) & teammate_ball(N, ND) & field_player(N)
    & ND <= 6 & ND + 3 < D & not restart_taker(N) & not recent_releaser(N).
// At kicking distance, act even if the old owner is out of view or a radio
// packet is missing. Do not start an unbounded second pursuit in that case.
local_ball_priority :- nearby_recovery.
local_ball_priority :- recovery_allowed & can_kick & not better_local
    & not close_lease_owner.
close_lease_owner :- lease_owner(Owner) & player_number(N) & Owner \== N
    & ball(D, _) & teammate_ball(Owner, OD) & OD <= D + 3.
can_play_ball :- can_kick & should_chase.
can_play_ball :- can_kick & local_ball_priority.
challenge_priority :- should_chase.
challenge_priority :- local_ball_priority.

recent_releaser(N) :- pass_request(N, _, T) & tick(Now) & Now - T < 6.
visible_carrier(4) :- player_number(4) & ball(D, _) & D <= 1.2
    & not restart_taker(4) & not recent_releaser(4).
visible_carrier(N) :- teammate_ball(N, D) & field_player(N) & D <= 1.2
    & not restart_taker(N) & not recent_releaser(N).
better_carrier(N) :- visible_carrier(M) & M < N.
controlled_carrier(N) :- visible_carrier(N) & not better_carrier(N).

// Preserve distance hysteresis without motion evidence; use arrival advantage
// when both runners have a fresh estimate.
clearly_better(N, D) :- intercept_time(N, C) & bid(M, _) & intercept_time(M, MC) & M \== N
    & not restart_taker(M) & MC + 2 < C.
clearly_better(N, D) :- bid(M, MD) & M \== N & not restart_taker(M)
    & not comparable_motion(N, M) & MD + 4 < D.
comparable_motion(N, M) :- intercept_time(N, _) & intercept_time(M, _).

// A pass intention is not a command to ignore a clearly nearer new receiver.
obsolete_receiver(N) :- bid(N, D) & clearly_better(N, D).

obsolete_receiver(N) :- not bid(N, _) & bid(M, D) & M \== N & D <= 6.

clearly_better(N, D) :- bid(M, MD) & M \== N & not restart_taker(M)
    & not comparable_motion(N, M) & MD <= 6 & MD + 3 < D.
