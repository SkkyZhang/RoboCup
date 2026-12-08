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
            assertEquals(List.of("move -35.0 -12.0"), out.actions);
            brain.hear(1, "play_on");
            brain.processFrame(frame(2, "((b) 10 0)"));
            assertEquals("dash 80.0", out.actions.get(1));
        }
    }

    @Test void attackerSearchesFacesApproachesDribblesAndShoots() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((g r) 50 0)"));
            brain.processFrame(frame(2, "((b) 10 30)"));
            brain.processFrame(frame(3, "((b) 10 5)"));
            brain.processFrame(frame(4, "((b) 0.5 0) ((g r) 40 -8)"));
            brain.processFrame(frame(5, "((b) 0.5 0) ((g r) 20 -8)"));
            brain.processFrame(frame(6, "((b) 0.5 0)"));
            assertEquals(List.of("turn 40.0", "turn 30.0", "dash 80.0",
                                 "kick 30.0 -8.0", "kick 100.0 -8.0", "turn 40.0"), out.actions);
        }
    }

    @Test void rightSideTargetsLeftGoalAndLostBallIsRemoved() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'r', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g l) 20 7) ((g r) 30 -20)"));
            brain.processFrame(frame(2, "((g l) 30 7)"));
            assertEquals(List.of("kick 100.0 7.0", "turn 40.0"), out.actions);
            for (jason.asSyntax.Literal belief : brain.getTS().getAg().getBB()) {
                assertNotEquals("ball", belief.getFunctor(), "Stale ball percept must be removed");
            }
        }
    }

    @Test void goalieClearsAwayFromOwnGoal() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.8 10) ((g l) 5 170)"));
            assertEquals(List.of("kick 100.0 -10.0"), out.actions);
        }
    }

    @Test void goalieGoesBackThenGuardsAndLeavesOnlyForNearBall() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((g r) 40 0)"));
            brain.processFrame(frame(2, "((g l) 30 20)"));
            brain.processFrame(frame(3, "((g l) 30 5)"));
            brain.processFrame(frame(4, "((g l) 5 0)"));
            brain.processFrame(frame(5, "((b) 20 30)"));
            brain.processFrame(frame(6, "((b) 20 5)"));
            brain.processFrame(frame(7, "((b) 8 0)"));
            assertEquals(List.of("turn 60.0", "turn 20.0", "dash 60.0", "turn 40.0",
                                 "turn 30.0", "dash 80.0"), out.actions);
        }
    }

    @Test void defenderWaitsForNearBallAndStaysInOwnHalf() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 2, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 30 0)"));
            brain.processFrame(frame(2, "((b) 10 0)"));
            brain.processFrame(frame(3, "((b) 10 0) ((g r) 50 0)"));
            brain.processFrame(frame(4, "((b) 0.5 0) ((g r) 50 0)"));
            assertEquals(List.of("dash 80.0", "turn 60.0", "kick 100.0 0.0"), out.actions);
        }
    }

    @Test void playersGoBackToKickOffPositionAfterGoal() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "before_kick_off", policy, false)) {
            brain.processFrame(frame(0, "((b) 10 0)"));
            brain.hear(1, "play_on");
            brain.processFrame(frame(1, "((b) 10 0)"));
            brain.hear(2, "goal_l_1");
            brain.processFrame(frame(2, "((b) 10 0)"));
            brain.processFrame(frame(3, "((b) 10 0)"));
            brain.hear(3, "play_on");
            brain.processFrame(frame(4, "((b) 10 0)"));
            brain.hear(4, "goal_l_2");
            brain.processFrame(frame(5, "((b) 10 0)"));
            assertEquals(List.of("move -12.0 -6.0", "dash 80.0", "move -12.0 -6.0",
                                 "dash 80.0", "move -12.0 -6.0"), out.actions);
        }
    }

    @Test void includeBaseSurvivesJasonPathCutting() {
        Path input = Path.of("/robocup/agents/player.asl");
        String actual = JasonBrain.includeBase(input);
        String expectedWindows = "src:" + input.toAbsolutePath().normalize().toString();
        String expectedUnix = "//robocup/agents/player.asl";
        assertTrue(
                actual.equals(expectedWindows) || actual.equals(expectedUnix),
                "Unexpected includeBase result: " + actual
        );
    }

    @Test void goalModeDropsTheScore() {
        assertEquals("goal_r", JasonBrain.mode("goal_r_12"));
        assertEquals("play_on", JasonBrain.mode("play_on"));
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
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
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
