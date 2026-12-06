import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JasonBrainTest {
    private final Path policy = Path.of(System.getProperty("robocup.root"), "agents/player.asl");

    static final class Commands implements SendCommand {
        final List<String> actions = new ArrayList<>();
        public void move(double x, double y) { actions.add("move " + x + " " + y); }
        public void turn(double angle) { actions.add("turn " + angle); }
        public void turn_neck(double angle) { actions.add("neck " + angle); }
        public void dash(double power) { actions.add("dash " + power); }
        public void kick(double power, double angle) { actions.add("kick " + power + " " + angle); }
        public void say(String message) { actions.add("say " + message); }
        public void changeView(String angle, String quality) { }
        public void bye() { actions.add("bye"); }
    }

    private static VisualInfo frame(int tick, String objects) throws Exception {
        VisualInfo info = new VisualInfo("(see " + tick + " " + objects + ")");
        info.parse();
        return info;
    }

    @Test void positionsOnceAndWaitsForKickOff() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 2, "before_kick_off", policy, false)) {
            brain.processFrame(frame(0, "((b) 10 0)"));
            brain.processFrame(frame(1, "((b) 10 0)"));
            assertEquals(List.of("move -28.0 -18.0"), out.actions);
            brain.hear(1, "play_on");
            brain.processFrame(frame(2, "((b) 10 0)"));
            assertEquals("dash 80.0", out.actions.get(1));
        }
    }

    @Test void searchesFacesApproachesAndShootsThroughActualAsl() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((g r) 50 0)"));
            brain.processFrame(frame(2, "((b) 10 30)"));
            brain.processFrame(frame(3, "((b) 10 5)"));
            brain.processFrame(frame(4, "((b) 0.5 0) ((g r) 30 -8)"));
            brain.processFrame(frame(5, "((b) 0.5 0)"));
            assertEquals(List.of("turn 40.0", "turn 30.0", "dash 80.0",
                                 "kick 100.0 -8.0", "turn 40.0"), out.actions);
        }
    }

    @Test void rightSideTargetsLeftGoalAndLostBallIsRemoved() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'r', 1, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g l) 30 7) ((g r) 30 -20)"));
            brain.processFrame(frame(2, "((g l) 30 7)"));
            assertEquals(List.of("kick 100.0 7.0", "turn 40.0"), out.actions);
            for (jason.asSyntax.Literal belief : brain.getTS().getAg().getBB()) {
                assertNotEquals("ball", belief.getFunctor(), "Stale ball percept must be removed");
            }
        }
    }

    @Test void editingAgentSpeakChangesBehaviorWithoutEditingJava(@TempDir Path directory) throws Exception {
        Path custom = directory.resolve("custom.asl");
        Files.writeString(custom, "+tick(T) <- turn(17).\n");
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Custom", 'l', 1, "play_on", custom, false)) {
            brain.processFrame(frame(1, "((b) 10 0)"));
            assertEquals(List.of("turn 17.0"), out.actions);
        }
    }

    @Test void timeOverStopsFurtherDecisions() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false)) {
            brain.hear(1, "time_over");
            brain.processFrame(frame(2, "((b) 10 0)"));
            assertFalse(brain.isRunning());
            assertTrue(out.actions.isEmpty());
        }
    }

    @Test void directionOnlyBallDoesNotBecomeAnImaginaryKickableBall() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((B) 20) ((g r) 30 0)"));
            assertEquals(List.of("turn 40.0"), out.actions);
        }
    }

    @Test void missingPolicyFailsClearly(@TempDir Path directory) {
        assertThrows(java.io.IOException.class, () ->
            new JasonBrain(new Commands(), "Test", 'l', 1, "play_on",
                           directory.resolve("missing.asl"), false));
    }
}
