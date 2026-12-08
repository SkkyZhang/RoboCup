import static jason.asSyntax.ASSyntax.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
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
    private final String teamName;
    private final char side;
    private final int number;
    private final BlockingQueue<VisualInfo> frames = new ArrayBlockingQueue<>(1);
    private final Thread worker;
    private volatile boolean running = true;
    private volatile String playMode;
    private List<Literal> percepts = List.of();
    private boolean bodyActionSent;

    public JasonBrain(SendCommand commands, String team, char side, int number,
                      String playMode) throws Exception {
        this(commands, team, side, number, playMode,
             Path.of(System.getProperty("robocup.root", "."), "agents", "player.asl"), true);
    }

    // Also used by deterministic tests, which drive the very same reasoning engine.
    JasonBrain(SendCommand commands, String team, char side, int number,
               String playMode, Path source, boolean startWorker) throws Exception {
        if (!Files.isRegularFile(source)) {
            throw new IOException("AgentSpeak source not found: " + source.toAbsolutePath());
        }
        this.commands = commands;
        this.teamName = team;
        this.name = team + "_" + number;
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
        if (!running) return;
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
            } else if (object.m_type.startsWith("player")) {
                // Format is typically "player", "player <team>", or "player <team> <unum>"
                String[] parts = object.m_type.trim().split("\\s+");
                if (parts.length >= 2) {
                    if (parts[1].equals(teamName)) {
                        next.add(percept("teammate", object));
                    } else {
                        next.add(percept("opponent", object));
                    }
                } else {
                    // Team unknown at far distance: treat conservatively as a potential opponent
                    next.add(percept("opponent", object));
                }
            }
        }
        next.add(createLiteral("tick", createNumber(frame.getTime())));
        percepts = next;
        bodyActionSent = false;
        for (int cycle = 0; cycle < 256; cycle++) {
            getTS().reasoningCycle();
            if (getTS().canSleep()) return;
        }
        throw new IllegalStateException("AgentSpeak did not finish within 256 reasoning cycles");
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
            if (running && !bodyActionSent) {
                switch (term.getFunctor()) {
                    case "move" -> {
                        requireArity(term, 2);
                        commands.move(clamp(value(term, 0), -52.5, 0),
                                      clamp(value(term, 1), -34, 34));
                    }
                    case "turn" -> {
                        requireArity(term, 1);
                        commands.turn(clamp(value(term, 0), -180, 180));
                    }
                    case "dash" -> {
                        requireArity(term, 1);
                        commands.dash(clamp(value(term, 0), -100, 100));
                    }
                    case "kick" -> {
                        requireArity(term, 2);
                        commands.kick(clamp(value(term, 0), 0, 100),
                                      clamp(value(term, 1), -180, 180));
                    }
                    default -> throw new IllegalArgumentException("Unsupported action: " + term);
                }
                bodyActionSent = true;
                success = true;
                System.out.println("[" + name + "] " + term);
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
        // Team communication is a future extension; do not invent beliefs here.
    }

    @Override public void hear(int time, String message) {
        playMode = mode(message);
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
