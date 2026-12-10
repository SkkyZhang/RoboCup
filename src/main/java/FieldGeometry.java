import static jason.asSyntax.ASSyntax.*;
import java.util.ArrayList;
import java.util.List;
import jason.asSyntax.Literal;

/** Landmark fixes and coordinate transforms, optionally using a recent measured heading. */
final class FieldGeometry {
    record Anchor(double x, double y, double rx, double ry) { }
    static double x(ObjectInfo o) { return o.m_distance * Math.cos(Math.toRadians(o.m_direction)); }
    static double y(ObjectInfo o) { return o.m_distance * Math.sin(Math.toRadians(o.m_direction)); }

    record Pose(double x, double y, double ux, double uy) {
        Pose rotate(double degrees) {
            double a = Math.toRadians(degrees), c = Math.cos(a), s = Math.sin(a);
            return new Pose(x, y, ux * c + uy * s, uy * c - ux * s);
        }
        Pose travel(double distance, double direction) {
            double a = Math.toRadians(direction), bx = distance * Math.cos(a), by = distance * Math.sin(a);
            return new Pose(x + ux * bx + uy * by, y - uy * bx + ux * by, ux, uy);
        }
        double fieldX(double bx, double by) { return x + ux * bx + uy * by; }
        double fieldY(double bx, double by) { return y - uy * bx + ux * by; }
        double bodyX(double fx, double fy) { return (fx - x) * ux - (fy - y) * uy; }
        double bodyY(double fx, double fy) { return (fx - x) * uy + (fy - y) * ux; }
    }
    record Fix(Pose pose, boolean headingObserved) { }

    static Fix locate(VisualInfo frame, char side, Pose prior) {
        List<Anchor> anchors = new ArrayList<>();
        for (ObjectInfo o : frame.m_objects) {
            if (!Float.isFinite(o.m_distance) || o.m_distance < 0 || !Float.isFinite(o.m_direction)) continue;
            double[] fixed = fixed(o);
            if (fixed != null) anchors.add(new Anchor(fixed[0], fixed[1], x(o), y(o)));
        }
        Anchor a = null, b = null;
        double span = 0;
        for (Anchor p : anchors) for (Anchor q : anchors) {
            double d = Math.hypot(p.x - q.x, p.y - q.y);
            if (d > span) { span = d; a = p; b = q; }
        }
        double sign = side == 'l' ? 1 : -1;
        if (span >= 5) {
            double rx = b.rx - a.rx, ry = b.ry - a.ry;
            double measured = Math.hypot(rx, ry);
            if (Math.abs(measured - span) <= Math.max(1.5, span * .05)) {
                double h = Math.atan2(b.y - a.y, b.x - a.x) - Math.atan2(ry, rx);
                double c = Math.cos(h), s = Math.sin(h);
                return new Fix(new Pose(sign * (a.x - c * a.rx + s * a.ry),
                    sign * (a.y - s * a.rx - c * a.ry), sign * c, -sign * s), true);
            }
        }
        // A recent measured heading plus ONE landmark is enough to refresh
        // position. Narrow vision must not erase all geometry every other frame.
        if (prior != null && !anchors.isEmpty()) {
            Anchor p = anchors.stream().min(java.util.Comparator.comparingDouble(v -> Math.hypot(v.rx, v.ry))).orElseThrow();
            return new Fix(new Pose(sign * p.x - prior.ux * p.rx - prior.uy * p.ry,
                sign * p.y + prior.uy * p.rx - prior.ux * p.ry, prior.ux, prior.uy), false);
        }
        return null;
    }

    static void add(Pose p, List<Literal> percepts) {
        percepts.add(createLiteral("field_position", createNumber(p.x), createNumber(p.y)));
        percepts.add(createLiteral("attack_axis", createNumber(p.ux), createNumber(p.uy)));
    }

    private static double[] fixed(ObjectInfo o) {
        if (o instanceof FlagInfo f && f.m_out) return null;
        return switch (o.m_type) {
            case "goal l" -> new double[]{-52.5, 0};
            case "goal r" -> new double[]{52.5, 0};
            case "flag c" -> new double[]{0, 0};
            case "flag c t" -> new double[]{0, -34};
            case "flag c b" -> new double[]{0, 34};
            case "flag l t" -> new double[]{-52.5, -34};
            case "flag l b" -> new double[]{-52.5, 34};
            case "flag r t" -> new double[]{52.5, -34};
            case "flag r b" -> new double[]{52.5, 34};
            case "flag g l t" -> new double[]{-52.5, -7.01};
            case "flag g l b" -> new double[]{-52.5, 7.01};
            case "flag g r t" -> new double[]{52.5, -7.01};
            case "flag g r b" -> new double[]{52.5, 7.01};
            case "flag p l t" -> new double[]{-36, -20.16};
            case "flag p l c" -> new double[]{-36, 0};
            case "flag p l b" -> new double[]{-36, 20.16};
            case "flag p r t" -> new double[]{36, -20.16};
            case "flag p r c" -> new double[]{36, 0};
            case "flag p r b" -> new double[]{36, 20.16};
            default -> null;
        };
    }
}
