/** Bounded kinematic estimates, not tactical decisions or privileged world state. */
final class InterceptionModel {
    record Arrival(int cycles, double x, double y) { }
    static Arrival estimate(double px, double py, double vx, double vy, double heading,
            double bx, double by, double bvx, double bvy, double ballDecay,
            double acceleration, double playerDecay, double maxSpeed, double inertia) {
        // Re-simulate a run toward each future ball position. A turn consumes a
        // cycle and momentum persists through turns; dash direction is approximate.
        for (int t = 0; t <= 30; t++) {
            double travel = (1 - Math.pow(ballDecay, t)) / (1 - ballDecay);
            double tx = bx + bvx * travel, ty = by + bvy * travel;
            double x = px, y = py, dx = vx, dy = vy, h = heading;
            if (Math.hypot(tx-x, ty-y) <= 0.9) return new Arrival(t, tx, ty);
            for (int step = 0; step < t; step++) {
                double aim = Math.atan2(ty-y, tx-x);
                double error = Math.atan2(Math.sin(aim-h), Math.cos(aim-h));
                if (Math.abs(error) > Math.toRadians(35) && Math.hypot(tx-x,ty-y) > 4) {
                    double limit = Math.PI / (1 + inertia * Math.hypot(dx,dy));
                    h += Math.copySign(Math.min(Math.abs(error),limit),error);
                } else {
                    dx += acceleration * Math.cos(aim); dy += acceleration * Math.sin(aim);
                    double v = Math.hypot(dx,dy);
                    if (v > maxSpeed) { dx *= maxSpeed/v; dy *= maxSpeed/v; }
                }
                x += dx; y += dy; dx *= playerDecay; dy *= playerDecay;
                // A runner can wait at the rendezvous until the ball arrives.
                if (Math.hypot(tx-x,ty-y) <= 0.9) return new Arrival(t,tx,ty);
            }
        }
        return null; // Outside the reliable horizon: use the existing fallback.
    }
}
