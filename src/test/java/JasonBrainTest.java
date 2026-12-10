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
        final List<String> radio = new ArrayList<>();
        public void move(double x, double y) { actions.add("move " + x + " " + y); }
        public void turn(double angle) { actions.add("turn " + angle); }
        public void turn_neck(double angle) { actions.add("neck " + angle); }
        public void dash(double power) { actions.add("dash " + power); }
        public void dash(double power, double angle) {
            if (Math.abs(angle) < 0.001) dash(power);
            else actions.add("dash " + power + " " + angle);
        }
        public void kick(double power, double angle) { actions.add("kick " + power + " " + angle); }
        public void say(String message) { radio.add(message); }
        public void tackle(double power) { actions.add("tackle " + power); }
        public void catchBall(double angle) { actions.add("catch " + angle); }
        public void changeView(String angle, String quality) { }
        public void bye() { actions.add("bye"); }
    }

    private static VisualInfo frame(int tick, String objects) throws Exception {
        VisualInfo info = new VisualInfo("(see " + tick + " " + objects + ")");
        info.parse();
        return info;
    }

    private static void assertKick(String action, double min, double max, double angle) {
        String[] parts = action.split(" ");
        assertEquals("kick", parts[0]);
        double power = Double.parseDouble(parts[1]);
        assertTrue(power >= min && power <= max, "Power outside useful range: " + action);
        assertEquals(angle, Double.parseDouble(parts[2]), 0.001);
    }

    @Test void positionsOnceAndWaitsForKickOff() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 2, "before_kick_off", policy, false)) {
            brain.processFrame(frame(0, "((b) 10 0)"));
            brain.processFrame(frame(1, "((b) 10 0)"));
            assertEquals(List.of("move -35.0 -12.0"), out.actions);
            brain.hear(1, "play_on");
            brain.processFrame(frame(2, "((b) 10 0)"));
            assertEquals(List.of("move -35.0 -12.0"), out.actions, "No rotating body-relative support target");
        }
    }

    @Test void attackerSearchesFacesApproachesDribblesAndShoots() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((g r) 50 0)"));
            brain.processFrame(frame(2, "((b) 10 30)"));
            brain.processFrame(frame(3, "((b) 10 5)"));
            brain.processFrame(frame(4, "((b) 0.5 0) ((g r) 40 -8)"));
            brain.processFrame(frame(6, "((b) 0.5 0) ((g r) 20 -8)"));
            brain.processFrame(frame(7, ""));
            assertEquals(6, out.actions.size());
            assertEquals(List.of("turn 40.0", "dash 100.0 30.0", "dash 100.0 5.0"), out.actions.subList(0,3));
            assertKick(out.actions.get(3), 40, 50, -8);
            assertEquals(List.of("kick 100.0 -8.0", "turn 40.0"), out.actions.subList(4,6));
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

    @Test void goalieScansInsteadOfBlindClearance() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.8 10) ((g l) 5 170)"));
            assertEquals(List.of("turn 40.0"), out.actions);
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
            assertEquals(List.of("turn 40.0", "turn 20.0", "dash 60.0", "turn 40.0",
                                 "turn 30.0", "dash 100.0"), out.actions);
        }
    }

    @Test void defenderWithoutLeaseWaitsInsteadOfRunningAwayFromTheBall() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 2, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 30 0)"));
            brain.processFrame(frame(2, "((b) 10 0)"));
            brain.processFrame(frame(3, "((b) 10 0) ((g r) 50 0)"));
            brain.processFrame(frame(4, "((b) 0.5 0) ((g r) 50 0)"));
            assertTrue(out.actions.stream().anyMatch(a -> a.startsWith("kick")), "A ball at the feet must not wait for a missing grant");
            assertTrue(out.actions.stream().noneMatch(a -> a.startsWith("dash")), "Missing grant must not reverse a runner toward support");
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
            assertEquals(List.of("move -12.0 -6.0", "dash 100.0", "move -12.0 -6.0",
                                 "dash 100.0", "move -12.0 -6.0"), out.actions);
        }
    }

    @Test void attackerPassesToVisibleForwardTeammate() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 40 0) ((p \"Test\" 5) 10 30) ((p \"Other\" 8) 50 25) ((p \"Other\" 9) 50 -25)"));
            assertEquals(1, out.actions.size());
            assertKick(out.actions.get(0), 40, 50, 30);
        }
    }

    @Test void blockedPassIsRejectedAndUnknownTeamsAreNotReceivers() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 40 0) ((p \"Test\" 5) 10 30) ((p \"Other\" 2) 5 30)"));
            brain.processFrame(frame(2, "((b) 0.5 0) ((g r) 40 0) ((p) 10 30)"));
            assertEquals(1, out.actions.size());
            assertKick(out.actions.get(0), 35, 50, -60);
        }
    }

    @Test void nonOwnerSupportsRatherThanChasingAfterLosingSightOfTeammate() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 5, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 10 0) ((p \"Test\" 4) 8 0)"));
            brain.processFrame(frame(2, "((b) 10 0)"));
            assertTrue(out.actions.isEmpty(), "Without orientation, watch rather than spin around a moving relative offset");
            for (var belief : brain.getTS().getAg().getBB()) {
                assertNotEquals("teammate", belief.getFunctor());
                assertNotEquals("teammate_ball", belief.getFunctor());
            }
        }
    }

    @Test void equalDistanceUsesLowerNumberToAvoidBothChasing() throws Exception {
        Commands four = new Commands(), five = new Commands();
        try (JasonBrain a = new JasonBrain(four, "Test", 'l', 4, "play_on", policy, false);
             JasonBrain b = new JasonBrain(five, "Test", 'l', 5, "play_on", policy, false)) {
            a.processFrame(frame(1, "((b) 10 0) ((p \"Test\" 5) 20 0)"));
            b.processFrame(frame(1, "((b) 10 0) ((p \"Test\" 4) 20 0)"));
            assertEquals(List.of("dash 100.0"), four.actions);
            assertTrue(five.actions.isEmpty());
        }
    }

    @Test void defenderYieldsToCloserFieldPlayer() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 2, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 10 0) ((p \"Test\" 4) 8 0)"));
            assertTrue(out.actions.isEmpty());
        }
    }

    @Test void goalieRespondsToNearThreatDespiteStalePositionAndSmallAngle() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((g r) 40 0)")); // bad/stale x estimate
            brain.processFrame(frame(2, "((b) 5 15)"));
            assertEquals(List.of("turn 40.0", "dash 100.0 15.0"), out.actions);
        }
    }

    @Test void equalDistancePossessionDoesNotMakeBothPlayersKick() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 5, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 20 0) ((p \"Test\" 4) 1 0)"));
            assertFalse(out.actions.stream().anyMatch(a -> a.startsWith("kick")));
            assertEquals(1, out.actions.size());
        }
    }

    @Test void openShotTakesPriorityOverPressurePass() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'r', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g l) 20 0) ((p \"Test\" 5) 10 30) ((p \"Other\" 2) 4 -40)"));
            assertEquals(List.of("kick 100.0 0.0"), out.actions);
            brain.processFrame(frame(2, "((b) 0.5 0) ((g l) 40 0) ((p \"Test\" 5) 10 30) ((p \"Other\" 2) 4 30)"));
            assertEquals(1, out.actions.stream().filter(x -> x.startsWith("kick")).count(), "Do not kick again immediately after a shot");
            brain.processFrame(frame(3, "((b) 0.5 0) ((g l) 40 0) ((p \"Test\" 5) 10 30)"));
            assertEquals(2, out.actions.stream().filter(x -> x.startsWith("kick")).count(), "The two-cycle cooldown releases promptly");
        }
    }

    private static String landmark(String name, double x, double y, double px, double py) {
        double dx = x - px, dy = y - py;
        return "((" + name + ") " + Math.hypot(dx, dy) + " "
            + Math.toDegrees(Math.atan2(dy, dx)) + ") ";
    }

    private static String located(double x, double y) {
        return landmark("g r", 52.5, 0, x, y) + landmark("f c", 0, 0, x, y);
    }

    @Test void equalDistanceWithNoMutualVisionHasOneRadioAssignedChaser() throws Exception {
        Commands a = new Commands(), b = new Commands();
        try (JasonBrain four = new JasonBrain(a, "Test", 'l', 4, "play_on", policy, false);
             JasonBrain five = new JasonBrain(b, "Test", 'l', 5, "play_on", policy, false)) {
            five.processFrame(frame(1, "((b) 10 0)"));
            four.hearTeammate(1, 5, "b100");
            four.processFrame(frame(1, "((b) 10 0)"));
            assertEquals("\"o4_1\"", a.radio.get(0));
            five.hearTeammate(1, 4, "o4_1");
            a.actions.clear(); b.actions.clear();
            four.processFrame(frame(3, "((b) 10 0)"));
            five.processFrame(frame(3, "((b) 10 0)"));
            assertEquals(List.of("dash 100.0"), a.actions);
            assertTrue(b.actions.isEmpty());
        }
    }

    @Test void chaseLeaseHandoffIsFutureDatedAndNeverOverlaps() throws Exception {
        Commands a = new Commands(), b = new Commands();
        try (JasonBrain four = new JasonBrain(a, "Test", 'l', 4, "play_on", policy, false);
             JasonBrain five = new JasonBrain(b, "Test", 'l', 5, "play_on", policy, false)) {
            four.hearTeammate(1, 5, "b20");
            four.processFrame(frame(1, "((b) 10 0)"));
            assertEquals("\"o5_1\"", a.radio.get(0));
            five.hearTeammate(1, 4, "o5_1");
            five.processFrame(frame(2, "((b) 2 0)"));
            assertFalse(b.actions.contains("dash 100.0"));
            a.actions.clear(); b.actions.clear();
            four.processFrame(frame(3, "((b) 10 0)"));
            five.processFrame(frame(3, "((b) 2 0)"));
            assertFalse(a.actions.contains("dash 100.0"));
            assertEquals(List.of("dash 100.0"), b.actions);
        }
    }

    @Test void droppedAssignmentStopsChasingRatherThanCreatingSecondOwner() throws Exception {
        Commands a = new Commands(), b = new Commands();
        try (JasonBrain four = new JasonBrain(a, "Test", 'l', 4, "play_on", policy, false);
             JasonBrain five = new JasonBrain(b, "Test", 'l', 5, "play_on", policy, false)) {
            four.hearTeammate(1, 5, "b20");
            four.processFrame(frame(1, "((b) 10 0)"));
            a.actions.clear();
            four.processFrame(frame(3, "((b) 10 0)"));
            five.processFrame(frame(3, "((b) 2 0)")); // no grant delivered
            assertFalse(a.actions.contains("dash 100.0"));
            assertFalse(b.actions.contains("dash 100.0"));
        }
    }

    @Test void supportRunsToForwardWidePointAndDefenderToRearPoint() throws Exception {
        Commands forward = new Commands(), defender = new Commands();
        try (JasonBrain five = new JasonBrain(forward, "Test", 'l', 5, "play_on", policy, false);
             JasonBrain two = new JasonBrain(defender, "Test", 'l', 2, "play_on", policy, false)) {
            five.processFrame(frame(1, "((b) 15 0) ((g r) 40 0)"));
            two.processFrame(frame(1, "((b) 30 0) ((g r) 50 0)"));
            double forwardAngle = Double.parseDouble(forward.actions.get(0).split(" ")[2]);
            double rearAngle = Double.parseDouble(defender.actions.get(0).split(" ")[2]);
            assertEquals(Math.toDegrees(Math.atan2(10, 13)), forwardAngle, .001);
            assertEquals(Math.toDegrees(Math.atan2(-9, 20)), rearAngle, .001);
        }
    }

    @Test void supportActuallyDashesWhenAlignedWithMovingSupportPoint() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 5, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 15 0) ((g r) 40 -90)"));
            assertTrue(out.actions.get(0).startsWith("dash 90.0"));
            assertTrue(out.actions.stream().noneMatch(a -> a.startsWith("turn")));
        }
    }

    @Test void realGoalieCatchesInPenaltyAreaBeforeKickingAndHonoursCooldown() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false, true)) {
            brain.processFrame(frame(1, located(-50, 0) + "((b) 1.1 15 -2 0)"));
            brain.processFrame(frame(2, located(-50, 0) + "((b) 0.8 0)"));
            brain.processFrame(frame(6, located(-50, 0) + "((b) 1.1 15)"));
            assertEquals("catch 15.0", out.actions.get(0));
            assertEquals("turn 40.0", out.actions.get(1));
            assertEquals("catch 15.0", out.actions.get(2));
        }
    }

    @Test void ordinaryPlayerAndKeeperOutsidePenaltyAreaCannotCatch() throws Exception {
        for (boolean registered : List.of(false, true)) {
            Commands out = new Commands();
            try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false, registered)) {
                brain.processFrame(frame(1, located(0, 25) + "((b) 0.8 0)"));
                assertTrue(out.actions.stream().noneMatch(a -> a.startsWith("catch")));
            }
        }
    }

    @Test void fastCrossingBallUsesClosestApproachRatherThanCurrentDirection() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false)) {
            // Current bearing 45 degrees, but the relative trajectory crosses
            // the goalkeeper's position: do not waste the only body action turning.
            brain.processFrame(frame(1, "((b) 6 45 -3 0)"));
            assertEquals(List.of("dash 0.0"), out.actions);
        }
    }

    @Test void duplicateVisualTimeDoesNotIssueTwoBodyCommands() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 5 0)"));
            brain.processFrame(frame(1, "((b) 5 0)"));
            assertEquals(List.of("dash 100.0"), out.actions);
        }
    }

    @Test void includeBaseSurvivesJasonPathCutting() {
        Path input = Path.of("/robocup/agents/player.asl");
        String base = JasonBrain.includeBase(input);
        String expectedWindows = "src:" + input.toAbsolutePath().normalize().toString();
        String expectedUnix = "//robocup/agents/player.asl";
        assertTrue(
                base.equals(expectedWindows) || base.equals(expectedUnix),
                "Unexpected includeBase result: " + base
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

    @Test void keeperDistributesToAnUnmarkedTeammateInsteadOfClearing() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "free_kick_l", policy, false)) {
            brain.processFrame(frame(1, located(-50, 0) + "((b) 0.5 0) ((p \"Test\" 2) 12 20)"));
            assertKick(out.actions.get(0), 45, 55, 20);
            assertEquals(List.of("\"q2\""), out.radio);
        }
    }

    @Test void receiverMarkingRejectsForwardPassButAllowsSidewaysOutlet() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 40 0) "
                + "((p \"Test\" 5) 10 0) ((p \"Other\" 2) 12 0) "
                + "((p \"Test\" 2) 8 90) ((p \"Other\" 3) 3 -30)"));
            assertEquals(List.of("\"p2\""), out.radio);
            assertKick(out.actions.get(0), 45, 60, 90);
        }
    }

    @Test void surroundedCarrierDoesNotKickIntoOpponents() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 40 0) "
                + "((p \"Other\" 2) 2 0) ((p \"Other\" 3) 2 60) ((p \"Other\" 4) 2 -60)"));
            assertEquals(List.of("turn 40.0"), out.actions);
        }
    }

    @Test void passNoticeTransfersOnlyAnUnfrozenLeaseAndRecipientDoesNotReturnPass() throws Exception {
        Commands captain = new Commands(), recipient = new Commands();
        try (JasonBrain a = new JasonBrain(captain, "Test", 'l', 4, "play_on", policy, false);
             JasonBrain b = new JasonBrain(recipient, "Test", 'l', 5, "play_on", policy, false)) {
            a.processFrame(frame(1, "((b) 10 0)")); // freeze slot 1 for player 4
            a.hearTeammate(2, 1, "p5");
            a.processFrame(frame(2, "((b) 10 0)"));
            assertEquals("\"o4_1\"", captain.radio.get(1));
            a.processFrame(frame(3, "((b) 10 0)"));
            assertEquals("\"o5_2\"", captain.radio.get(2));
            b.hearTeammate(3, 4, "o5_2");
            b.hearTeammate(4, 4, "p5");
            b.processFrame(frame(6, "((b) 0.5 0) ((g r) 40 0) ((p \"Test\" 4) 10 30)"));
            assertTrue(recipient.radio.stream().noneMatch(x -> x.equals("\"p4\"")));
            assertKick(recipient.actions.get(0), 40, 50, 0);
        }
    }

    @Test void touchlineOutletIsRejectedAndKeeperUsesInfieldOutlet() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "free_kick_l", policy, false)) {
            brain.processFrame(frame(1, located(-40, 28) + "((b) 0.5 0) "
                + "((p \"Test\" 4) 5 90) ((p \"Test\" 2) 10 -45)"));
            assertEquals(List.of("\"q2\""), out.radio);
        }
    }

    @Test void keeperWaitsForAnActualReceiverBeforeRestartPass() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 1, "free_kick_l", policy, false)) {
            brain.processFrame(frame(1, located(-50, 0) + "((b) 0.5 0)"));
            brain.processFrame(frame(19, located(-50, 0) + "((b) 0.5 0)"));
            assertEquals(List.of("turn 40.0", "turn 40.0"), out.actions);
            brain.processFrame(frame(21, located(-50, 0) + "((b) 0.5 0) ((p \"Test\" 5) 12 0)"));
            assertKick(out.actions.get(2), 45, 55, 0);
            brain.processFrame(frame(22, located(-50, 0) + "((b) 0.5 0)"));
            assertEquals(1, out.actions.stream().filter(x -> x.startsWith("kick")).count());
        }
    }

    private static boolean hasBelief(JasonBrain brain, String functor) {
        for (jason.asSyntax.Literal b : brain.getTS().getAg().getBB())
            if (b.getFunctor().equals(functor)) return true;
        return false;
    }

    @Test void restartTakerCannotDribbleAfterPlayOnOrAfterTheYieldTimerExpires() throws Exception {
        for (char side : new char[]{'l', 'r'}) {
            Commands out = new Commands();
            try (JasonBrain brain = new JasonBrain(out, "Test", side, 4, "kick_off_" + side, policy, false)) {
                String goal = side == 'l' ? "g r" : "g l";
                brain.processFrame(frame(1, "((b) 0.5 0) ((" + goal + ") 40 0) ((p \"Test\" 2) 10 150)"));
                assertEquals("\"q2\"", out.radio.get(0));
                brain.hear(2, "play_on");
                brain.processFrame(frame(2, "((b) 0.5 0)"));
                brain.processFrame(frame(24, "((b) 0.5 0) ((" + goal + ") 20 0)"));
                assertEquals(1, out.actions.stream().filter(x -> x.startsWith("kick")).count());
                assertTrue(hasBelief(brain, "restart_touch_blocked"), "No timeout may authorise a second touch");
            }
        }
    }

    @Test void freeKickCornerThrowInAndGoalkeeperRestartAllUseTheSecondTouchGuard() throws Exception {
        for (char side : new char[]{'l', 'r'}) for (String kind : List.of(
                "free_kick", "indirect_free_kick", "corner_kick", "kick_in", "goal_kick", "goalie_catch_ball")) {
            int number = kind.equals("goal_kick") || kind.equals("goalie_catch_ball") ? 1 : 4;
            Commands out = new Commands();
            try (JasonBrain brain = new JasonBrain(out, "Test", side, number, kind + "_" + side, policy, false)) {
                String anchors = side == 'l' ? "((g r) 92.5 0) ((f c) 40 0)" : "((g l) 92.5 0) ((f c) 40 0)";
                brain.processFrame(frame(1, anchors + "(("+(side == 'l' ? "g r" : "g l")+") 92.5 0) ((b) 0.5 0) ((p \"Test\" 5) 10 30) ((p \"Other\" 8) 50 25) ((p \"Other\" 9) 50 -25)"));
                assertTrue(out.actions.get(0).startsWith("kick"), kind);
                brain.hear(2, "play_on");
                brain.processFrame(frame(2, "((b) 0.5 0)"));
                assertTrue(hasBelief(brain, "restart_touch_blocked"), kind);
            }
        }
    }

    @Test void visibleOtherTouchUnlocksTakerButProximityAndPassRadioDoNot() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "kick_off_l", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 40 0) ((p \"Test\" 2) 10 150)"));
            brain.hear(2, "play_on");
            brain.hearTeammate(2, 5, "p4");
            brain.processFrame(frame(2, "((b) 0.5 0) ((p \"Test\" 5) 0.8 0)"));
            assertTrue(hasBelief(brain, "restart_touch_blocked"));
            brain.processFrame(frame(3, "((b) 0.5 0) ((p \"Other\" 2) 12 0 k)"));
            assertTrue(hasBelief(brain, "restart_touch_blocked"), "A distant kick is not ball contact");
            brain.processFrame(frame(4, "((b) 0.5 0) ((p \"Other\" 2) 0.8 0 k)"));
            assertFalse(hasBelief(brain, "restart_touch_blocked"));
            brain.processFrame(frame(21, "((b) 10 0)")); // next slot now belongs to the unlocked captain
            brain.processFrame(frame(24, "((b) 0.5 0) ((g r) 20 0)"));
            assertEquals(2, out.actions.stream().filter(x -> x.startsWith("kick")).count());
        }
    }

    @Test void newRefereeStoppageClearsGuardAndRejectsOldRestartRadio() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "kick_off_l", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 40 0) ((p \"Test\" 2) 10 150)"));
            brain.hear(2, "play_on");
            brain.hear(3, "kick_off_fault_l");
            brain.hearTeammate(1, 2, "q5");
            brain.processFrame(frame(3, "((b) 0.5 0)"));
            assertFalse(hasBelief(brain, "restart_touch_blocked"));
            assertFalse(hasBelief(brain, "restart_taker"));
            assertEquals(1, out.actions.stream().filter(x -> x.startsWith("kick")).count());
        }
    }

    @Test void opponentsRestartAndFaultPauseNeverEnterDribblePolicy() throws Exception {
        for (String mode : List.of("kick_off_r", "free_kick_r", "free_kick_fault_l", "offside_l")) {
            Commands out = new Commands();
            try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, mode, policy, false)) {
                brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 20 0)"));
                assertTrue(out.actions.stream().noneMatch(x -> x.startsWith("kick")), mode);
                if (mode.equals("free_kick_r")) assertEquals("dash 60.0 180.0", out.actions.get(0));
            }
        }
    }

    @Test void kickOffWithoutAnOutletScansInsteadOfDribbling() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "kick_off_l", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 40 0)"));
            assertEquals(List.of("turn 40.0"), out.actions);
        }
    }

    @Test void captainRetainsRestartReceiverAfterNormalPassNoticeExpires() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.hearTeammate(1, 2, "q5");
            brain.hearTeammate(20, 2, "b1");
            brain.hearTeammate(20, 5, "b100");
            brain.processFrame(frame(21, "((b) 30 0)"));
            assertEquals(List.of("\"o5_8\""), out.radio, "Do not give a restart taker the ball back");
        }
    }

    @Test void serverKickCounterAnnouncesTouchesButOutgoingCommandsAloneDoNot() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 5, "play_on", policy, false)) {
            brain.senseBody("(sense_body 2 (kick 0))");
            brain.senseBody("(sense_body 3 (kick 0))");
            brain.processFrame(frame(3, "((b) 10 0)"));
            assertTrue(out.radio.stream().noneMatch(x -> x.startsWith("\"t")));
            brain.senseBody("(sense_body 4 (kick 1))");
            brain.processFrame(frame(4, "((b) 10 0)"));
            assertEquals("\"t3\"", out.radio.get(out.radio.size() - 1));
            brain.senseBody("(sense_body 3 (kick 2))"); // out of order is ignored
            brain.processFrame(frame(5, "((b) 10 0)"));
            assertEquals(1, out.radio.stream().filter(x -> x.startsWith("\"t")).count());
        }
    }

    @Test void confirmedTeammateTouchUnlocksEvenWhenItWasOutsideTheFieldOfView() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "kick_off_l", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 40 0) ((p \"Test\" 2) 10 150)"));
            brain.hear(2, "play_on");
            brain.hearTeammate(3, 5, "t1"); // not provably after the restart kick
            brain.processFrame(frame(3, "((b) 0.5 0)"));
            assertTrue(hasBelief(brain, "restart_touch_blocked"));
            brain.hearTeammate(4, 5, "t9"); // future touch is invalid
            brain.processFrame(frame(4, "((b) 0.5 0)"));
            assertTrue(hasBelief(brain, "restart_touch_blocked"));
            brain.hearTeammate(5, 5, "t4");
            brain.processFrame(frame(5, "((b) 0.5 0)"));
            assertFalse(hasBelief(brain, "restart_touch_blocked"));
        }
    }

    @Test void droppedBodyPacketsUseALowerBoundRatherThanInventingARecentTouch() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 5, "play_on", policy, false)) {
            brain.senseBody("(sense_body 0 (kick 0))");
            brain.senseBody("(sense_body 10 (kick 1))");
            brain.processFrame(frame(10, "((b) 10 0)"));
            assertEquals("\"t0\"", out.radio.get(0));
        }
    }

    @Test void protocolGuardBlocksASecondRestartKickEvenWithAnUnsafeCustomPolicy(@TempDir Path dir) throws Exception {
        Path source = dir.resolve("unsafe.asl");
        Files.writeString(source, "+tick(T) <- kick(12, 0).\n");
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "kick_off_l", source, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0)"));
            brain.hear(2, "play_on");
            brain.processFrame(frame(2, "((b) 0.5 0)"));
            assertEquals(List.of("kick 12.0 0.0"), out.actions);
        }
    }

    @Test void centralGoalkeeperDoesNotBlockBothCornersForEitherSide() throws Exception {
        for (char side : new char[]{'l', 'r'}) {
            Commands out = new Commands();
            try (JasonBrain brain = new JasonBrain(out, "Test", side, 4, "play_on", policy, false)) {
                String goal = side == 'l' ? "g r" : "g l";
                brain.processFrame(frame(1, "((b) 0.5 0) ((" + goal + ") 20 0) ((p \"Other\" 1 goalie) 19 0)"));
                String[] action = out.actions.get(0).split(" ");
                assertEquals("kick", action[0]);
                assertEquals(100, Double.parseDouble(action[1]));
                assertTrue(Math.abs(Double.parseDouble(action[2])) > 5, "Aim beside the goalkeeper");
            }
        }
    }

    @Test void longForwardOutletUsesFirmPassAndNamesReceiver() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 45 0) ((p \"Test\" 5) 30 10) ((p \"Other\" 8) 50 25) ((p \"Other\" 9) 50 -25)"));
            assertEquals(1, out.actions.size());
            assertKick(out.actions.get(0), 85, 100, 10);
            assertEquals(List.of("\"p5\""), out.radio);
        }
    }

    @Test void blockedLongPassIsNotBlindlyKickedThroughDefender() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 45 0) ((p \"Test\" 5) 30 10) ((p \"Other\" 2) 15 10)"));
            assertTrue(out.radio.stream().noneMatch(x -> x.equals("\"p5\"")));
            assertTrue(out.actions.stream().noneMatch(x -> x.startsWith("kick 84")));
        }
    }

    @Test void clearOpenFieldUsesLongerPushButNearbyPressureKeepsControl() throws Exception {
        for (boolean pressure : List.of(false, true)) {
            Commands out = new Commands();
            try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
                brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 45 0)" + (pressure ? " ((p \"Other\" 2) 2 90)" : "")));
                assertKick(out.actions.get(0), pressure ? 8 : 40, pressure ? 18 : 50, pressure ? -60 : 0);
            }
        }
    }

    @Test void allShotLanesBlockedChoosesSidewaysPassRatherThanForcedShot() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, "((b) 0.5 0) ((g r) 20 0) ((p \"Other\" 2) 3 0) ((p \"Test\" 5) 10 90)"));
            assertEquals(1, out.actions.size());
            assertKick(out.actions.get(0), 50, 65, 90);
            assertEquals(List.of("\"p5\""), out.radio);
        }
    }

    @Test void localisationCanProvideAShotWhenGoalObjectIsOutsideVision() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, landmark("f c", 0, 0, 30, 0)
                + landmark("f r t", 52.5, -34, 30, 0) + "((b) 0.5 0)"));
            String[] shot = out.actions.get(0).split(" ");
            assertEquals("kick", shot[0]);
            assertEquals(100, Double.parseDouble(shot[1]));
            assertEquals(0, Double.parseDouble(shot[2]), 0.001);
        }
    }

    @Test void defensivePressureWithoutOutletCanClearAlongSafeInfieldChannel() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 4, "play_on", policy, false)) {
            brain.processFrame(frame(1, located(-40, 0) + "((b) 0.5 0) ((p \"Other\" 2) 4 -30)"));
            assertKick(out.actions.get(0), 85, 100, 60);
        }
    }

    @Test void defenderWithPossessionCanAlsoFinishAnOpenChance() throws Exception {
        Commands out = new Commands();
        try (JasonBrain brain = new JasonBrain(out, "Test", 'l', 2, "play_on", policy, false)) {
            brain.hearTeammate(1, 4, "o2_1");
            brain.processFrame(frame(3, "((b) 0.5 0) ((g r) 20 0)"));
            assertEquals(List.of("kick 100.0 0.0"), out.actions);
        }
    }
}
