import static jason.asSyntax.ASSyntax.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

import jason.architecture.AgArch;
import jason.asSemantics.ActionExec;
import jason.asSemantics.Agent;
import jason.asSemantics.TransitionSystem;
import jason.asSyntax.Literal;
import jason.asSyntax.NumberTerm;
import jason.asSyntax.Structure;
import jason.runtime.Settings;

/**
 * One embedded Jason agent per RoboCup player.
 * Java supplies percepts and translates actions; soccer decisions live in player.asl.
 * The socket receiver never runs the reasoner: a bounded queue keeps only the latest
 * complete visual frame, so slow reasoning cannot build an ever-growing backlog.
 */
public final class JasonBrain extends AgArch implements SensorInput, AutoCloseable {
    private final SendCommand commands;
    private final String name;
    private final String team;
    private final char side;
    private final int number;
    private final BlockingQueue<VisualInfo> frames = new ArrayBlockingQueue<>(1);
    private final Thread worker;
    private volatile boolean running = true;
    private volatile String playMode;
    private List<Literal> percepts = List.of();
    private boolean bodyActionSent;
    private boolean radioSent;
    private boolean neckSent;
    private double frameNeck, commandedNeck;
    private int neckCommandTime = -100;
    private final java.util.NavigableMap<Integer, Double> neckSamples = new java.util.TreeMap<>();
    private final boolean goalie;
    static final int CHASE_CYCLES = 3;
    private FieldGeometry.Pose pose;
    private int poseTime = -1, headingTime = -100, absoluteTime = -100;
    private double speed, speedDirection, motionHeadingOffset, inertia = 5, ballDecay = 0.94;
    private int speedTime = -100, pendingTurnTime = -100;
    private double kickRate = 0.027, ballSpeedMax = 3, playerSize = 0.3, ballSize = 0.085, kickMargin = 0.7;
    private double runAcceleration = 0.6, runDecay = 0.4, runMaxSpeed = 1.2;
    private double pendingTurn;
    private String requestedView = "normal";
    private record Seen(int time, double x, double y, double vx, double vy) { }
    private Seen lastBall;
    // Short body-frame tracking survives a temporary loss of field landmarks.
    private double trackX, trackY, trackVX, trackVY;
    private int trackFrame = -1, trackSeen = -100;

    private final Map<Integer, Seen> knownTeammates = new HashMap<>();
    private final Map<String, Seen> knownOpponents = new HashMap<>();
    private int frameTime = -1;
    private int lastCatch = -100;
    private int restartKickTime = -1;
    private int restartTaker = -1;
    private int restartTakerTime = -1;
    private int bodyTime = -1, kickCount = -1, confirmedTouch = -1;
    private int restartEpoch;
    private int refereeTime = -1;
    private boolean tackleKnown;
    private int tackleUntil = -1, tackleCycles = 10;
    private double tackleDistance = 2, tackleWidth = 1.25, tackleExponent = 6;
    private double catchRange = 1.2;
    private int catchBan = 5;
    private record Report(int time, double distance) { }
    private final Map<Integer, Report> reports = new HashMap<>();
    private int passSender, passReceiver, passTime = -100;
    private final Map<Integer, Integer> assignments = new HashMap<>();

    public JasonBrain(SendCommand commands, String team, char side, int number,
                      String playMode) throws Exception {
        this(commands, team, side, number, playMode, number == 1);
    }

    public JasonBrain(SendCommand commands, String team, char side, int number,
                      String playMode, boolean goalie) throws Exception {
        this(commands, team, side, number, playMode,
             Path.of(System.getProperty("robocup.root", "."), "agents", "player.asl"), true, goalie);
    }

    // Also used by deterministic tests, which drive the very same reasoning engine.
    JasonBrain(SendCommand commands, String team, char side, int number,
               String playMode, Path source, boolean startWorker) throws Exception {
        this(commands, team, side, number, playMode, source, startWorker, number == 1);
    }

    JasonBrain(SendCommand commands, String team, char side, int number,
               String playMode, Path source, boolean startWorker, boolean goalie) throws Exception {
        this.goalie = goalie;
        if (!Files.isRegularFile(source)) {
            throw new IOException("AgentSpeak source not found: " + source.toAbsolutePath());
        }
        this.commands = commands;
        this.name = team + "_" + number;
        this.team = team;
        this.side = side;
        this.number = number;
        this.playMode = mode(playMode);
        Agent agent = new Agent();
        agent.setConsiderToAddMIForThisAgent(false);
        new TransitionSystem(agent, null, new Settings(), this);
        agent.initAg();
        // include("x.asl") is resolved next to this file
        agent.setASLSrc(includeBase(source));
        agent.loadInitialAS(source.toAbsolutePath().toString());
        if (agent.getPL().size() == 0) {
            throw new IOException("No AgentSpeak plans loaded from " + source);
        }
        worker = new Thread(this::runReasoner, "jason-" + name);
        worker.setDaemon(true);
        if (startWorker) worker.start();
        System.out.println("Jason controller ready: " + name + " (" + source + ")");
    }

    // Jason 3.3 cuts the text up to the first ':' and one leading '/', so add something to cut
    static String includeBase(Path source) {
        String absolute = source.toAbsolutePath().normalize().toString();
        return absolute.startsWith("/") ? "/" + absolute : "src:" + absolute;
    }

    private void runReasoner() {
        try {
            while (running) processFrame(frames.take());
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (Exception exception) {
            System.err.println("Jason controller failed for " + name);
            exception.printStackTrace();
        } finally {
            running = false;
            commands.bye();
        }
    }

    /** Run a frame to quiescence, including action feedback, before taking another. */
    synchronized void processFrame(VisualInfo frame) {
        if (!running || frame.getTime() <= frameTime) return;
        frameTime = frame.getTime();
        var neckSample = neckSamples.floorEntry(frameTime);
        frameNeck = neckSample == null ? 0 : neckSample.getValue();
        if (neckCommandTime >= 0 && frameTime > neckCommandTime
                && (neckSample == null || neckSample.getKey() <= neckCommandTime))
            frameNeck = commandedNeck; // one-cycle command prediction until sensor confirmation
        // Keep raw packets immutable: every downstream angle is body-relative.
        if (frameNeck != 0) {
            VisualInfo corrected = new VisualInfo(frame.m_message);
            try { corrected.parse(); }
            catch (IOException e) { throw new IllegalStateException("Previously parsed visual packet became invalid", e); }
            for (ObjectInfo o : corrected.m_objects)
                o.m_direction = (float)normalizeAngle(o.m_direction + frameNeck);
            frame = corrected;
        }
        List<Literal> next = new ArrayList<>();
        next.add(createLiteral("player_number", createNumber(number)));
        next.add(createLiteral("side", createAtom(String.valueOf(side))));
        next.add(createLiteral("play_mode", createAtom(playMode)));
        // Unknown/capitalized objects have no reliable distance: do not expose them.
        for (ObjectInfo object : frame.m_objects) {
            if (!Float.isFinite(object.m_distance) || object.m_distance < 0
                    || !Float.isFinite(object.m_direction)) continue;
            if (object.m_type.equals("ball")) {
                next.add(percept("ball", object));
            } else if (object.m_type.equals(side == 'l' ? "goal r" : "goal l")) {
                next.add(percept("goal", object));
            } else if (object.m_type.equals(side == 'l' ? "goal l" : "goal r")) {
                next.add(percept("own_goal", object));
            }
        }
        updateGeometry(frame, next);
        updateBallTrack(frame, next);
        next.add(createLiteral("neck_angle", createNumber(frameNeck)));
        if (neckSample != null && frameTime - neckSample.getKey() <= 2
                && neckSample.getKey() > neckCommandTime)
            next.add(createLiteral("neck_ready"));
        next.add(createLiteral("chase_period", createNumber(CHASE_CYCLES)));
        next.add(createLiteral("requested_view", createAtom(requestedView)));
        next.add(createLiteral("catch_range", createNumber(Math.min(catchRange, 1.2))));
        if (tackleKnown && frameTime < tackleUntil) next.add(createLiteral("tackle_locked"));
        if (tackleKnown && frameTime >= tackleUntil) next.add(createLiteral("tackle_available"));
        next.add(createLiteral("tackle_shape", createNumber(tackleDistance), createNumber(tackleWidth), createNumber(tackleExponent)));
        if (goalie) next.add(createLiteral("is_goalie"));
        if (goalie && frameTime - lastCatch >= catchBan) next.add(createLiteral("catch_available"));
        reports.entrySet().removeIf(e -> frameTime - e.getValue().time() > 12);
        assignments.entrySet().removeIf(e -> e.getKey() < frameTime / CHASE_CYCLES - 1);
        if (frameTime - passTime <= 18) next.add(createLiteral("pass_request",
            createNumber(passSender), createNumber(passReceiver), createNumber(passTime)));
        reports.forEach((n, r) -> next.add(createLiteral("ball_report", createNumber(n),
            createNumber(r.distance()), createNumber(r.time()))));
        assignments.forEach((slot, owner) -> next.add(createLiteral("chaser_assignment",
            createNumber(slot), createNumber(owner))));
        // Relative geometry only: tactical eligibility and selection remain in ASL.
        ObjectInfo ball = frame.m_objects.stream()
            .filter(o -> o.m_type.equals("ball") && visible(o)).findFirst().orElse(null);
        if (speedTime <= frameTime && frameTime - speedTime <= 2) {
            double a = Math.toRadians(speedDirection + motionHeadingOffset);
            next.add(createLiteral("self_velocity", createNumber(speed * Math.cos(a)), createNumber(speed * Math.sin(a))));
        }
        if (ball != null) {
            double gap = Math.max(0, ball.m_distance - playerSize - ballSize);
            double effectiveness = Math.max(0.1, 1 - 0.25 * Math.abs(ball.m_direction) / 180 - 0.25 * gap / kickMargin);
            next.add(createLiteral("kick_model", createNumber(kickRate * effectiveness), createNumber(ballDecay), createNumber(ballSpeedMax)));
        }
        for (ObjectInfo object : frame.m_objects) {
            if (!(object instanceof PlayerInfo player) || !visible(player)
                    || player.m_teamName.isEmpty()) continue;
            if (team.equals(player.m_teamName)) {
                if (player.m_uniformName <= 0 || player.m_uniformName == number) continue;
                next.add(createLiteral("teammate", createNumber(player.m_uniformName),
                    createNumber(player.m_distance), createNumber(player.m_direction)));
                if (ball != null) {
                    double angle = Math.toRadians(player.m_direction - ball.m_direction);
                    double distance = Math.sqrt(Math.max(0, player.m_distance * player.m_distance
                        + ball.m_distance * ball.m_distance
                        - 2 * player.m_distance * ball.m_distance * Math.cos(angle)));
                    next.add(createLiteral("teammate_ball", createNumber(player.m_uniformName),
                        createNumber(distance)));
                }
            } else {
                next.add(percept("opponent", player));
                if (player.m_goalie) next.add(percept("opponent_goalie", player));
                if (ball != null) next.add(createLiteral("opponent_ball", createNumber(Math.hypot(
                    FieldGeometry.x(player) - FieldGeometry.x(ball), FieldGeometry.y(player) - FieldGeometry.y(ball)))));
            }
        }
        if (ball != null && Float.isFinite(ball.m_distChange) && Float.isFinite(ball.m_dirChange)) {
            double a = Math.toRadians(ball.m_direction);
            double w = Math.toRadians(ball.m_dirChange);
            double vx = ball.m_distChange * Math.cos(a) - ball.m_distance * w * Math.sin(a);
            double vy = ball.m_distChange * Math.sin(a) + ball.m_distance * w * Math.cos(a);
            if (speedTime <= frameTime && frameTime - speedTime <= 2) {
                double heading = Math.toRadians(speedDirection + motionHeadingOffset);
                next.add(createLiteral("ball_velocity", createNumber(vx + speed * Math.cos(heading)),
                    createNumber(vy + speed * Math.sin(heading))));
            }
            double bx = FieldGeometry.x(ball), by = FieldGeometry.y(ball);
            double speed2 = vx * vx + vy * vy;
            double t = speed2 < 1e-8 ? 0 : Math.max(0, Math.min(3, -(bx * vx + by * vy) / speed2));
            double px = bx + t * vx, py = by + t * vy;
            next.add(createLiteral("ball_motion", createNumber(ball.m_distChange), createNumber(ball.m_dirChange)));
            next.add(createLiteral("ball_path", createNumber(t), createNumber(Math.hypot(px, py)),
                createNumber(Math.toDegrees(Math.atan2(py, px)))));
        }
        addInterceptions(frame, ball, next);
        // A visible other player's kick close to the ball is evidence of a
        // subsequent touch. Mere proximity, elapsed time or play_on is not.
        if (ball != null) for (ObjectInfo o : frame.m_objects) {
            if (!(o instanceof PlayerInfo p) || !p.m_kicking || !visible(p)
                    || p.m_teamName.isEmpty() || (team.equals(p.m_teamName) && p.m_uniformName == number)) continue;
            double gap = Math.hypot(FieldGeometry.x(p) - FieldGeometry.x(ball),
                                    FieldGeometry.y(p) - FieldGeometry.y(ball));
            // Be conservative: a missed/out-of-view kick leaves the guard set.
            if (gap <= 1.0) noteTouch(team.equals(p.m_teamName) ? p.m_uniformName : -1, frameTime - 1);
        }
        if (confirmedTouch >= 0 && frameTime - confirmedTouch <= 12)
            next.add(createLiteral("confirmed_touch", createNumber(confirmedTouch)));
        if (restartKickTime >= 0) next.add(createLiteral("restart_touch_blocked"));
        if (restartTaker > 0) next.add(createLiteral("restart_taker", createNumber(restartTaker)));
        next.add(createLiteral("restart_epoch", createNumber(restartEpoch)));
        next.add(createLiteral("tick", createNumber(frame.getTime())));
        percepts = next;
        bodyActionSent = false;
        neckSent = false;
        radioSent = false;
        for (int cycle = 0; cycle < 256; cycle++) {
            if (!running) return;
            getTS().reasoningCycle();
            if (getTS().canSleep()) return;
        }
        throw new IllegalStateException("AgentSpeak did not finish within 256 reasoning cycles");
    }

    /** Bounded sensor memory and kinematics; ASL still chooses tactics. */
    private void updateGeometry(VisualInfo frame, List<Literal> next) {
        int dt = poseTime < 0 ? 0 : frameTime - poseTime;
        FieldGeometry.Pose prior = pose;
        if (pendingTurnTime >= poseTime && pendingTurnTime < frameTime) {
            if (prior != null) prior = prior.rotate(pendingTurn);
            // Turning the body does not rotate its existing world velocity.
            if (speedTime <= pendingTurnTime) motionHeadingOffset -= pendingTurn;
        }
        if (prior != null && speedTime <= frameTime && frameTime - speedTime <= 2 && dt <= 3)
            prior = prior.travel(speed * dt, speedDirection + motionHeadingOffset);
        if (frameTime - headingTime > 8) prior = null;
        FieldGeometry.Fix fix = FieldGeometry.locate(frame, side, prior);
        if (fix != null) {
            pose = fix.pose(); absoluteTime = frameTime;
            if (fix.headingObserved()) headingTime = frameTime;
        } else pose = prior != null && dt <= 3 && speedTime <= frameTime && frameTime - speedTime <= 2 ? prior : null;
        poseTime = frameTime;
        if (pose == null) return;
        FieldGeometry.add(pose, next);
        next.add(createLiteral("position_age", createNumber(frameTime - absoluteTime)));
        next.add(createLiteral("heading_age", createNumber(frameTime - headingTime)));
        double selfX = 0, selfY = 0;
        if (speedTime <= frameTime && frameTime - speedTime <= 2) {
            selfX = speed * Math.cos(Math.toRadians(speedDirection + motionHeadingOffset));
            selfY = speed * Math.sin(Math.toRadians(speedDirection + motionHeadingOffset));
        }
        ObjectInfo ball = null;
        java.util.Set<Integer> visibleTeam = new java.util.HashSet<>();
        java.util.Set<String> visibleOpp = new java.util.HashSet<>();
        for (ObjectInfo o : frame.m_objects) {
            if (!visible(o)) continue;
            if (o.m_type.equals("ball")) ball = o;
            if (!(o instanceof PlayerInfo p) || p.m_teamName.isEmpty()) continue;
            Seen seen = observation(p, selfX, selfY);
            if (team.equals(p.m_teamName) && p.m_uniformName > 0 && p.m_uniformName != number) {
                knownTeammates.put(p.m_uniformName, seen); visibleTeam.add(p.m_uniformName);
            } else if (!team.equals(p.m_teamName) && p.m_uniformName > 0) {
                String id = p.m_teamName + ":" + p.m_uniformName;
                knownOpponents.put(id, seen); visibleOpp.add(id);
            }
        }
        knownTeammates.entrySet().removeIf(e -> frameTime - e.getValue().time > 3);
        knownOpponents.entrySet().removeIf(e -> frameTime - e.getValue().time > 4);
        knownTeammates.forEach((n, v) -> {
            if (!visibleTeam.contains(n)) addMemory(next, "teammate_memory", n, v);
            double bx = v.vx * pose.ux() - v.vy * pose.uy();
            double by = v.vx * pose.uy() + v.vy * pose.ux();
            next.add(createLiteral("teammate_velocity", createNumber(n), createNumber(bx), createNumber(by)));
        });
        knownOpponents.forEach((id, v) -> { if (!visibleOpp.contains(id)) addMemory(next, "opponent_memory", -1, v); });
        // A subset's second-last X cannot exceed the true second-last X.
        // Use this as a conservative bound, including unidentified uniforms;
        // current observations only, so stale positions cannot advance the line.
        double[] line = frame.m_objects.stream()
            .filter(o -> o instanceof PlayerInfo p && visible(p) && !p.m_teamName.isEmpty() && !team.equals(p.m_teamName))
            .mapToDouble(o -> pose.fieldX(FieldGeometry.x(o), FieldGeometry.y(o))).sorted().toArray();
        if (line.length < 2) {
            // Distinct identified opponents remain useful for brief view changes.
            // Pull each old X back by a speed bound; never extrapolate it forward.
            line = knownOpponents.values().stream().filter(v -> frameTime - v.time <= 3)
                .mapToDouble(v -> v.x - (frameTime - v.time) * 1.2).sorted().toArray();
        }
        if (line.length >= 2) {
            next.add(createLiteral("opponent_line", createNumber(line[line.length - 2])));
        }
        Seen observed = ball == null ? null : observation(ball, selfX, selfY);
        if (observed != null) {
            next.add(createLiteral("ball_field", createNumber(observed.x), createNumber(observed.y)));
            lastBall = observed;
        } else if (lastBall != null && frameTime - lastBall.time <= 3) {
            addMemory(next, "ball_memory", -1, lastBall);
            double age = frameTime - lastBall.time;
            double travel = (1 - Math.pow(ballDecay, age)) / (1 - ballDecay);
            next.add(createLiteral("ball_memory_field", createNumber(lastBall.x + lastBall.vx * travel),
                createNumber(lastBall.y + lastBall.vy * travel), createNumber(age)));
        }
        // Candidate trajectory samples, not a Java tactical choice. ASL chooses
        // whether to leave the line and which reachable sample to pursue.
        if (goalie && observed != null && ball != null
                && Float.isFinite(ball.m_distChange) && Float.isFinite(ball.m_dirChange)
                && speedTime <= frameTime && frameTime - speedTime <= 2) {
            double magnitude = Math.hypot(observed.vx, observed.vy);
            next.add(createLiteral("observed_ball_speed", createNumber(magnitude)));
            for (int t = 1; t <= 12; t++) {
                double travel = (1 - Math.pow(ballDecay, t)) / (1 - ballDecay);
                double x = observed.x + observed.vx * travel, y = observed.y + observed.vy * travel;
                double dx = pose.bodyX(x, y), dy = pose.bodyY(x, y);
                next.add(createLiteral("keeper_sample", createNumber(t), createNumber(Math.hypot(dx, dy)),
                    createNumber(Math.toDegrees(Math.atan2(dy, dx))), createNumber(x), createNumber(y)));
            }
        }
        Seen v = observed != null ? observed : lastBall;
        if (v != null && frameTime - v.time <= 3 && v.vx < -0.15) {
            double age = frameTime - v.time;
            double travel = (1 - Math.pow(ballDecay, age)) / (1 - ballDecay);
            double bx = v.x + v.vx * travel, by = v.y + v.vy * travel;
            double vx = v.vx * Math.pow(ballDecay, age), vy = v.vy * Math.pow(ballDecay, age);
            double distance = -50 - bx, remain = 1 - distance * (1 - ballDecay) / vx;
            if (distance < 0 && remain > 0 && remain <= 1) {
                double time = Math.log(remain) / Math.log(ballDecay);
                if (time <= 12) next.add(createLiteral("goal_crossing", createNumber(time), createNumber(by + distance * vy / vx)));
            }
        }
    }

    /** Short egocentric prediction, never authority for a blind kick/catch. */
    private void updateBallTrack(VisualInfo frame, List<Literal> next) {
        int dt = trackFrame < 0 ? 0 : frameTime - trackFrame;
        if (trackFrame >= 0 && pendingTurnTime >= trackFrame && pendingTurnTime < frameTime) {
            double r = Math.toRadians(-pendingTurn), c = Math.cos(r), sn = Math.sin(r);
            double x = trackX * c - trackY * sn, vx = trackVX * c - trackVY * sn;
            trackY = trackX * sn + trackY * c; trackX = x;
            trackVY = trackVX * sn + trackVY * c; trackVX = vx;
        }
        double sx = 0, sy = 0;
        if (speedTime <= frameTime && frameTime - speedTime <= 2) {
            double a = Math.toRadians(speedDirection + motionHeadingOffset);
            sx = speed * Math.cos(a); sy = speed * Math.sin(a);
        }
        if (dt > 0 && dt <= 6) {
            double travel = (1 - Math.pow(ballDecay, dt)) / (1 - ballDecay);
            trackX += trackVX * travel - sx * dt;
            trackY += trackVY * travel - sy * dt;
            trackVX *= Math.pow(ballDecay, dt); trackVY *= Math.pow(ballDecay, dt);
        }
        ObjectInfo ball = frame.m_objects.stream().filter(o -> o.m_type.equals("ball") && visible(o)).findFirst().orElse(null);
        if (ball != null) {
            trackX = FieldGeometry.x(ball); trackY = FieldGeometry.y(ball);
            trackVX = trackVY = 0;
            if (Float.isFinite(ball.m_distChange) && Float.isFinite(ball.m_dirChange)) {
                double a = Math.toRadians(ball.m_direction), w = Math.toRadians(ball.m_dirChange);
                trackVX = ball.m_distChange * Math.cos(a) - ball.m_distance * w * Math.sin(a) + sx;
                trackVY = ball.m_distChange * Math.sin(a) + ball.m_distance * w * Math.cos(a) + sy;
            }
            trackSeen = frameTime;
        } else if (frameTime - trackSeen <= 6 && dt <= 6) {
            int age = frameTime - trackSeen;
            double angle = Math.toDegrees(Math.atan2(trackY, trackX));
            if (age <= 3) next.add(createLiteral("ball_track", createNumber(Math.hypot(trackX, trackY)), createNumber(angle), createNumber(age)));
            next.add(createLiteral("last_ball_direction", createNumber(angle), createNumber(age)));
        }
        trackFrame = frameTime;
    }

    private Seen observation(ObjectInfo o, double sx, double sy) {
        double vx = 0, vy = 0;
        if (Float.isFinite(o.m_distChange) && Float.isFinite(o.m_dirChange)) {
            double a = Math.toRadians(o.m_direction), w = Math.toRadians(o.m_dirChange);
            vx = o.m_distChange * Math.cos(a) - o.m_distance * w * Math.sin(a) + sx;
            vy = o.m_distChange * Math.sin(a) + o.m_distance * w * Math.cos(a) + sy;
        }
        return new Seen(frameTime, pose.fieldX(FieldGeometry.x(o), FieldGeometry.y(o)),
            pose.fieldY(FieldGeometry.x(o), FieldGeometry.y(o)),
            pose.ux() * vx + pose.uy() * vy, -pose.uy() * vx + pose.ux() * vy);
    }

    private void addMemory(List<Literal> next, String functor, int number, Seen v) {
        int age = frameTime - v.time;
        double travel = functor.equals("ball_memory") ? (1 - Math.pow(ballDecay, age)) / (1 - ballDecay) : age;
        double bx = pose.bodyX(v.x + v.vx * travel, v.y + v.vy * travel);
        double by = pose.bodyY(v.x + v.vx * travel, v.y + v.vy * travel);
        double d = Math.hypot(bx, by), a = Math.toDegrees(Math.atan2(by, bx));
        if (number >= 0) next.add(createLiteral(functor, createNumber(number), createNumber(d), createNumber(a), createNumber(age)));
        else next.add(createLiteral(functor, createNumber(d), createNumber(a), createNumber(age)));
    }

    private static double normalizeAngle(double a) {
        return Math.toDegrees(Math.atan2(Math.sin(Math.toRadians(a)), Math.cos(Math.toRadians(a))));
    }

    private static boolean visible(ObjectInfo object) {
        return Float.isFinite(object.m_distance) && object.m_distance >= 0
            && Float.isFinite(object.m_direction);
    }

    private void addInterceptions(VisualInfo frame, ObjectInfo ball, List<Literal> next) {
        if (ball == null || speedTime > frameTime || frameTime-speedTime > 2
                || !Float.isFinite(ball.m_distChange) || !Float.isFinite(ball.m_dirChange)) return;
        double a = Math.toRadians(speedDirection + motionHeadingOffset);
        double sx = speed*Math.cos(a), sy = speed*Math.sin(a);
        double[] bv = observedVelocity(ball, sx, sy);
        addArrival(next, number, 0, 0, sx, sy, 0, ball, bv);
        for (ObjectInfo o : frame.m_objects) {
            if (!(o instanceof PlayerInfo p) || !visible(p) || !team.equals(p.m_teamName)
                    || p.m_uniformName <= 1 || p.m_uniformName == number
                    || !Float.isFinite(p.m_bodyDir) || !Float.isFinite(p.m_distChange)
                    || !Float.isFinite(p.m_dirChange)) continue;
            double[] v = observedVelocity(p,sx,sy);
            addArrival(next,p.m_uniformName,FieldGeometry.x(p),FieldGeometry.y(p),v[0],v[1],
                Math.toRadians(p.m_bodyDir + frameNeck),ball,bv);
        }
    }
    private static double[] observedVelocity(ObjectInfo o, double sx, double sy) {
        double a = Math.toRadians(o.m_direction), w = Math.toRadians(o.m_dirChange);
        return new double[]{sx + o.m_distChange*Math.cos(a)-o.m_distance*w*Math.sin(a),
            sy + o.m_distChange*Math.sin(a)+o.m_distance*w*Math.cos(a)};
    }
    private void addArrival(List<Literal> next, int n, double x, double y, double vx, double vy,
            double heading, ObjectInfo ball, double[] bv) {
        var result = InterceptionModel.estimate(x,y,vx,vy,heading,FieldGeometry.x(ball),
            FieldGeometry.y(ball),bv[0],bv[1],ballDecay,runAcceleration,runDecay,runMaxSpeed,inertia);
        if (result == null) return;
        next.add(createLiteral("intercept_time",createNumber(n),createNumber(result.cycles())));
        if (n == number) next.add(createLiteral("intercept_point",createNumber(Math.hypot(result.x(),result.y())),
            createNumber(Math.toDegrees(Math.atan2(result.y(),result.x())))));
    }

    private static Literal percept(String functor, ObjectInfo object) {
        return createLiteral(functor, createNumber(object.m_distance),
                             createNumber(object.m_direction));
    }

    @Override public Collection<Literal> perceive() {
        // Jason mutates this collection while updating its perceptual belief base.
        return new ArrayList<>(percepts);
    }

    @Override public void act(ActionExec action) {
        boolean success = false;
        try {
            Structure term = action.getActionTerm();
            if (running && term.getFunctor().equals("view")) {
                requireArity(term, 1);
                String width = term.getTerm(0).toString();
                if (!width.equals("normal") && !width.equals("narrow")) throw new IllegalArgumentException("Invalid view");
                if (!width.equals(requestedView)) { commands.changeView(width, "high"); requestedView = width; }
                success = true;
            } else if (running && term.getFunctor().equals("look")) {
                requireArity(term, 1);
                var sample = neckSamples.floorEntry(frameTime);
                if (neckSent || sample == null || frameTime - sample.getKey() > 2
                        || sample.getKey() <= neckCommandTime)
                    throw new IllegalArgumentException("Neck feedback unavailable or command already sent");
                // Compensate a body turn issued earlier in this same frame.
                double bodyTurn = pendingTurnTime == frameTime ? pendingTurn : 0;
                double target = clamp(normalizeAngle(value(term, 0) - bodyTurn), -90, 90);
                double delta = clamp(target - frameNeck, -180, 180);
                if (Math.abs(delta) > 3) {
                    commands.turn_neck(delta);
                    neckCommandTime = frameTime;
                    commandedNeck = target;
                }
                neckSent = true;
                success = true;
            } else if (running && (term.getFunctor().equals("report_ball")
                    || term.getFunctor().equals("assign_chaser") || term.getFunctor().equals("report_touch"))) {
                if (radioSent) throw new IllegalArgumentException("One radio message per frame");
                if (term.getFunctor().equals("report_touch")) {
                    requireArity(term, 1);
                    int time = (int)value(term, 0);
                    if (time != confirmedTouch || time < 0 || time > 999999)
                        throw new IllegalArgumentException("Unconfirmed touch");
                    commands.say("\"t" + time + "\"");
                } else if (term.getFunctor().equals("report_ball")) {
                    requireArity(term, 1);
                    int distance = (int)Math.round(clamp(value(term, 0), 0, 999.9) * 10);
                    commands.say("\"b" + distance + "\"");
                } else {
                    requireArity(term, 2);
                    int slot = (int)value(term, 0), owner = (int)value(term, 1);
                    if (number != 4 || slot != frameTime / CHASE_CYCLES + 1 || owner < 2 || owner > 5)
                        throw new IllegalArgumentException("Invalid captain assignment");
                    Integer prior = assignments.putIfAbsent(slot, owner);
                    if (prior != null && prior != owner) throw new IllegalArgumentException("Conflicting assignment");
                    commands.say("\"o" + owner + "_" + slot + "\"");
                }
                radioSent = true;
                success = true;
            } else if (running && !bodyActionSent) {
                switch (term.getFunctor()) {
                    case "move" -> {
                        requireArity(term, 2);
                        pose = null; lastBall = null; trackSeen = -100; trackFrame = -1; knownTeammates.clear(); knownOpponents.clear();
                        commands.move(clamp(value(term, 0), -52.5, 0),
                                      clamp(value(term, 1), -34, 34));
                    }
                    case "turn" -> {
                        requireArity(term, 1);
                        double desired = clamp(value(term, 0), -180, 180);
                        double freshSpeed = speedTime <= frameTime && frameTime - speedTime <= 2 ? speed : 0;
                        double moment = clamp(desired * (1 + inertia * freshSpeed), -180, 180);
                        commands.turn(moment);
                        pendingTurn = moment / (1 + inertia * freshSpeed);
                        pendingTurnTime = frameTime;
                    }
                    case "dash" -> {
                        if (term.getArity() == 1) commands.dash(clamp(value(term, 0), -100, 100));
                        else {
                            requireArity(term, 2);
                            commands.dash(clamp(value(term, 0), -100, 100), clamp(value(term, 1), -180, 180));
                        }
                    }
                    case "tackle" -> {
                        requireArity(term, 1);
                        if (!tackleKnown || frameTime < tackleUntil || !playMode.equals("play_on"))
                            throw new IllegalArgumentException("Tackle unavailable");
                        commands.tackle(clamp(value(term, 0), 0, 100));
                        tackleUntil = frameTime + tackleCycles;
                    }
                    case "catch_ball" -> {
                        requireArity(term, 1);
                        if (!goalie || frameTime - lastCatch < catchBan)
                            throw new IllegalArgumentException("Catch unavailable");
                        commands.catchBall(clamp(value(term, 0), -180, 180));
                        lastCatch = frameTime;
                    }
                    case "pass_ball", "restart_ball" -> {
                        requireArity(term, 3);
                        requireLegalKick();
                        int receiver = (int)value(term, 0);
                        if (receiver < 2 || receiver > 5 || receiver == number || radioSent)
                            throw new IllegalArgumentException("Invalid pass receiver or used radio");
                        commands.say("\"" + (ownRestart() ? "q" : "p") + receiver + "\"");
                        radioSent = true;
                        passSender = number; passReceiver = receiver; passTime = frameTime;
                        commands.kick(clamp(value(term, 1), 0, 100), clamp(value(term, 2), -180, 180));
                        recordKick();
                    }
                    case "kick" -> {
                        requireArity(term, 2);
                        requireLegalKick();
                        commands.kick(clamp(value(term, 0), 0, 100),
                                      clamp(value(term, 1), -180, 180));
                        recordKick();
                    }
                    default -> throw new IllegalArgumentException("Unsupported action: " + term);
                }
                bodyActionSent = true;
                success = true;
                System.out.println("[" + name + " t=" + frameTime + " " + playMode + "] " + term);
            }
        } catch (Exception exception) {
            System.err.println("Action failed: " + action.getActionTerm() + ": " + exception);
        }
        action.setResult(success);
        actionExecuted(action);
    }

    private static void requireArity(Structure term, int arity) {
        if (term.getArity() != arity) throw new IllegalArgumentException("Invalid arity: " + term);
    }

    private static double value(Structure term, int index) throws Exception {
        double result = ((NumberTerm) term.getTerm(index)).solve();
        if (!Double.isFinite(result)) throw new IllegalArgumentException("Non-finite action value");
        return result;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    @Override public void see(VisualInfo frame) {
        if (!running) return;
        // Only the socket receiver produces frames; the worker only consumes them.
        if (!frames.offer(frame)) {
            frames.poll();
            frames.offer(frame);
        }
    }

    @Override public void hear(int time, int direction, String message) {
        // Legacy, self, or unlabelled audio cannot establish own-team identity.
    }

    @Override public synchronized void hearTeammate(int time, int sender, String message) {
        if (sender < 1 || sender > 5 || sender == number || time < frameTime - 12) return;
        if (message.matches("t[0-9]{1,6}")) {
            int touch = Integer.parseInt(message.substring(1));
            if (touch >= restartEpoch && touch < time && time - touch <= 12) noteTouch(sender, touch);
        } else if (message.matches("[pq][2-5]")) {
            int receiver = message.charAt(1) - '0';
            if (time < restartEpoch) return;
            if (message.charAt(0) == 'q' && receiver != sender) { restartTaker = sender; restartTakerTime = time; }
            if (receiver != sender && time > passTime) {
                passSender = sender; passReceiver = receiver; passTime = time;
            }
        } else if (sender > 1 && message.matches("b[0-9]{1,4}")) {
            double distance = Integer.parseInt(message.substring(1)) / 10.0;
            Report old = reports.get(sender);
            if (old == null || time > old.time()) reports.put(sender, new Report(time, distance));
        } else if (sender == 4 && message.matches("o[2-5]_[0-9]{1,6}")) {
            int owner = message.charAt(1) - '0';
            int slot = Integer.parseInt(message.substring(3));
            // Assignments are immutable, future-dated leases. A lost announcement
            // yields no chaser for that slot, never an independent rival election.
            if (slot == time / CHASE_CYCLES + 1) assignments.putIfAbsent(slot, owner);
        }
    }

    @Override public synchronized void serverParameters(String message) {
        Matcher p = Pattern.compile("\\((dash_power_rate|player_decay|player_speed_max|catchable_area_l|catch_ban_cycle|inertia_moment|ball_decay|kick_power_rate|ball_speed_max|player_size|ball_size|kickable_margin|tackle_dist|tackle_width|tackle_exponent|tackle_cycles) ([0-9.]+)\\)").matcher(message);
        while (p.find()) {
            double value = Double.parseDouble(p.group(2));
            if (p.group(1).equals("dash_power_rate") && value > 0) runAcceleration = 100 * value;
            if (p.group(1).equals("player_decay") && value > 0 && value < 1) runDecay = value;
            if (p.group(1).equals("player_speed_max") && value > 0) runMaxSpeed = value;
            if (p.group(1).equals("kick_power_rate") && value > 0) kickRate = value;
            if (p.group(1).equals("ball_speed_max") && value > 0) ballSpeedMax = value;
            if (p.group(1).equals("player_size") && value > 0) playerSize = value;
            if (p.group(1).equals("ball_size") && value > 0) ballSize = value;
            if (p.group(1).equals("kickable_margin") && value > 0) kickMargin = value;
            if (p.group(1).equals("catchable_area_l") && value > 0) catchRange = value;
            if (p.group(1).equals("catch_ban_cycle") && value >= 0) catchBan = (int)value;
            if (p.group(1).equals("inertia_moment") && value >= 0) inertia = value;
            if (p.group(1).equals("tackle_cycles") && value >= 0) tackleCycles = (int)value;
            if (p.group(1).equals("tackle_dist") && value > 0) tackleDistance = value;
            if (p.group(1).equals("tackle_width") && value > 0) tackleWidth = value;
            if (p.group(1).equals("tackle_exponent") && value > 0) tackleExponent = value;
            if (p.group(1).equals("ball_decay") && value > 0 && value < 1) ballDecay = value;
        }
    }

    // Successful kick counters come from the server, not our outgoing command.
    // With missing body packets, the previous body time is a conservative lower
    // bound on when the newly counted kick happened.
    @Override public synchronized void senseBody(String message) {
        Matcher t = Pattern.compile("^\\(sense_body (\\d+)\\s").matcher(message);
        Matcher k = Pattern.compile("\\(kick (\\d+)\\)").matcher(message);
        if (!t.find() || !k.find()) return;
        int time = Integer.parseInt(t.group(1)), count = Integer.parseInt(k.group(1));
        if (time <= bodyTime) return;
        if (kickCount >= 0 && count > kickCount) {
            confirmedTouch = bodyTime;
            noteTouch(number, confirmedTouch);
        }
        Matcher head = Pattern.compile("\\(head_angle ([0-9.Ee+\\-]+)\\)").matcher(message);
        double sensorNeck = 0;
        if (head.find()) {
            sensorNeck = Double.parseDouble(head.group(1));
            if (Double.isFinite(sensorNeck) && Math.abs(sensorNeck) <= 90) {
                neckSamples.put(time, sensorNeck);
                while (neckSamples.size() > 32) neckSamples.pollFirstEntry();
            } else sensorNeck = 0;
        }
        Matcher motion = Pattern.compile("\\(speed ([0-9.Ee+\\-]+)(?: ([0-9.Ee+\\-]+))?\\)").matcher(message);
        if (motion.find()) {
            motionHeadingOffset = 0;
            speed = Double.parseDouble(motion.group(1));
            speedDirection = motion.group(2) == null ? 0 : normalizeAngle(Double.parseDouble(motion.group(2)) + sensorNeck);
            if (Double.isFinite(speed) && Double.isFinite(speedDirection)) speedTime = time;
            else { speed = 0; speedTime = -100; }
        }
        Matcher tackle = Pattern.compile("\\(tackle \\(expires (\\d+)\\)").matcher(message);
        if (tackle.find()) { tackleKnown = true; tackleUntil = time + Integer.parseInt(tackle.group(1)); }
        bodyTime = time; kickCount = count;
    }

    private void noteTouch(int kicker, int lowerBound) {
        if (kicker != number && restartKickTime >= 0 && lowerBound > restartKickTime)
            restartKickTime = -1;
        if (kicker != restartTaker && lowerBound > restartTakerTime) restartTaker = -1;
    }

    private boolean ownRestart() {
        return playMode.matches("(?:kick_off|free_kick|indirect_free_kick|corner_kick|kick_in|goal_kick|goalie_catch_ball)_" + side);
    }

    private void requireLegalKick() {
        if (restartKickTime >= 0) throw new IllegalArgumentException("Restart taker must wait for another touch");
        if (!playMode.equals("play_on") && !ownRestart())
            throw new IllegalArgumentException("Not our restart or play_on");
    }

    private void recordKick() {
        // A kick changes the trajectory: do not chase the pre-kick prediction.
        trackSeen = -100; lastBall = null;
        if (ownRestart()) { restartKickTime = frameTime; restartTaker = number; restartTakerTime = frameTime; }
    }

    @Override public synchronized void hear(int time, String message) {
        if (time < refereeTime) return;
        refereeTime = time;
        String nextMode = mode(message);
        if (!nextMode.equals(playMode) && !nextMode.equals("play_on")) {
            // A new stoppage cancels the previous restart's second-touch rule.
            // play_on alone does not: it is announced after the FIRST kick.
            restartKickTime = -1; restartTaker = -1; restartEpoch = time;
            passTime = -100;
        }
        playMode = nextMode;
        if (message.equals("time_over")) close();
    }

    // goal_l_3 -> goal_l, so AgentSpeak can match the mode without the score
    static String mode(String message) {
        return message.matches("goal_[lr]_\\d+") ? message.substring(0, 6) : message;
    }

    @Override public String getAgName() { return name; }
    @Override public boolean isRunning() { return running; }

    @Override public void close() {
        running = false;
        worker.interrupt();
    }
}
