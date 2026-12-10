import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
class TeamTacticsTest {
    private final Path policy = Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    private static VisualInfo frame(int t,String objects) throws Exception {
        var v = new VisualInfo("(see " + t + " " + objects + ")"); v.parse(); return v;
    }
    private static double term(JasonBrain b,String functor,int index) throws Exception {
        for(var p:b.getTS().getAg().getBB()) if(p.getFunctor().equals(functor))
            return ((jason.asSyntax.NumberTerm)p.getTerm(index)).solve();
        fail("Missing " + functor); return 0;
    }
    @Test void movingBallProducesLeadPointAndNoPredictionWithoutFreshSpeed() throws Exception {
        var out = new ReactionTest.Commands();
        try(var b = new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.senseBody("(sense_body 1 (speed 0 0) (head_angle 0) (kick 0))");
            b.processFrame(frame(1,"((b) 10 0 0 5.729578)"));
            assertTrue(term(b,"intercept_point",1)>15,"Run ahead of a laterally moving ball");
            assertTrue(out.actions.get(0).startsWith("dash") || out.actions.get(0).startsWith("turn"));
            var action=out.actions.get(0).split(" ");
            assertTrue(Double.parseDouble(action[action.length-1])>15);
            b.processFrame(frame(5,"((b) 10 0 0 5.729578)"));
            for(var p:b.getTS().getAg().getBB()) assertNotEquals("intercept_point",p.getFunctor());
        }
    }
    @Test void captainChoosesRunnerWhoCanInterceptInsteadOfNearerPlayerFacingAway() throws Exception {
        var out = new ReactionTest.Commands();
        try(var b = new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.senseBody("(sense_body 1 (speed 0 0) (head_angle 0) (kick 0))");
            // Captain is 10 m from ball; player 5 is 8 m away but facing backwards.
            b.processFrame(frame(1,"((b) 10 0 0 0) ((p \"Test\" 5) 2 0 -0.8 0 180 180)"));
            assertTrue(out.radio.contains("\"o4_1\""),out.radio.toString());
        }
    }
    @Test void opponentPossessionPullsNonChaserBackInsteadOfAttackingSpace() throws Exception {
        var out = new ReactionTest.Commands();
        try(var b = new JasonBrain(out,"Test",'l',5,"play_on",policy,false)) {
            // Self at (-10,0), ball at (0,0), opponent at (1,0).
            b.processFrame(frame(1,"((g r) 62.5 0) ((f c) 10 0) ((b) 10 0) ((p \"Other\" 2) 11 0)"));
            assertEquals(-3,term(b,"support_goal",0),0.01);
            assertEquals(11,term(b,"support_goal",1),0.01);
        }
    }
    @Test void absentTeammateHeadingDoesNotInventArrivalEstimate() throws Exception {
        var out = new ReactionTest.Commands();
        try(var b = new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.senseBody("(sense_body 1 (speed 0 0) (kick 0))");
            b.processFrame(frame(1,"((b) 10 0 0 0) ((p \"Test\" 5) 2 0 0 0)"));
            for(var p:b.getTS().getAg().getBB()) if(p.getFunctor().equals("intercept_time"))
                assertNotEquals(5,((jason.asSyntax.NumberTerm)p.getTerm(0)).solve());
        }
    }
    @Test void coveringDefenderDoesNotJoinAllOutAttack() throws Exception {
        for(char side:new char[]{'l','r'}) {
            var out = new ReactionTest.Commands();
            try(var b = new JasonBrain(out,"Test",side,2,"play_on",policy,false)) {
                String goal = side=='l' ? "r" : "l";
                b.processFrame(frame(1,"((g " + goal + ") 42.5 0) ((f c) 10 180) ((b) 15 0)"));
                assertEquals(-8,term(b,"support_goal",0),0.01);
            }
        }
    }
    @Test void motionModelPenalizesTurnAndOppositeMomentum() {
        var forward=InterceptionModel.estimate(0,0,0,0,0,10,0,0,0,.94,.6,.4,1.2,5);
        var backward=InterceptionModel.estimate(0,0,-.8,0,Math.PI,10,0,0,0,.94,.6,.4,1.2,5);
        assertNotNull(forward); assertNotNull(backward);
        assertTrue(backward.cycles()>forward.cycles());
    }
    @Test void ballTravellingTowardRunnerIsQuickerThanRecedingBall() {
        var incoming=InterceptionModel.estimate(0,0,0,0,0,10,0,-1,0,.94,.6,.4,1.2,5);
        var outgoing=InterceptionModel.estimate(0,0,0,0,0,10,0,1,0,.94,.6,.4,1.2,5);
        assertNotNull(incoming); assertNotNull(outgoing);
        assertTrue(incoming.cycles()<outgoing.cycles());
    }
}
