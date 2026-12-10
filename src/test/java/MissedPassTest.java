import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class MissedPassTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    private static VisualInfo frame(int t,String objects) throws Exception {
        VisualInfo v=new VisualInfo("(see "+t+" "+objects+")");v.parse();return v;
    }
    private JasonBrain receiver(ReactionTest.Commands out) throws Exception {
        var b=new JasonBrain(out,"Test",'l',3,"play_on",policy,false);
        b.hearTeammate(1,4,"o3_1");b.hearTeammate(2,4,"p3");return b;
    }
    private static void stationary(JasonBrain b,int t) {
        b.senseBody("(sense_body "+t+" (speed 0 0) (kick 0))");
    }
    @Test void missedPassBehindReceiverIsPursuedWithoutFieldLandmarks() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=receiver(out)) {
            stationary(b,3);b.processFrame(frame(3,"((b) 2 0 -3 0)"));
            stationary(b,4);b.processFrame(frame(4,""));
            assertEquals("dash 100.0 180.0",out.actions.get(out.actions.size()-1));
            assertTrue(out.actions.stream().noneMatch(a->a.startsWith("turn")));
            stationary(b,5);b.processFrame(frame(5,"((b) 3 170 1 0)"));
            assertEquals("dash 100.0 170.0",out.actions.get(out.actions.size()-1));
        }
    }
    @Test void stalePredictionOrientsOnceThenExpiresInsteadOfBlindChase() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=receiver(out)) {
            stationary(b,3);b.processFrame(frame(3,"((b) 2 0 -3 0)"));
            b.hearTeammate(5,4,"o3_2");
            stationary(b,7);b.processFrame(frame(7,""));
            assertEquals("turn 180.0",out.actions.get(out.actions.size()-1));
            int count=out.actions.size();
            stationary(b,8);b.processFrame(frame(8,""));
            assertEquals(count,out.actions.size(),"Do not repeat the same full turn after body rotation");
            b.hearTeammate(8,4,"o3_3");
            stationary(b,10);b.processFrame(frame(10,""));
            assertEquals("turn 40.0",out.actions.get(out.actions.size()-1));
        }
    }
    @Test void predictedBallInKickingRangeNeverAuthorisesBlindKick() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=receiver(out)) {
            stationary(b,3);b.processFrame(frame(3,"((b) 2 0 -1.5 0)"));
            stationary(b,4);b.processFrame(frame(4,""));
            assertTrue(out.actions.stream().noneMatch(a->a.startsWith("kick")));
            assertTrue(out.actions.get(out.actions.size()-1).startsWith("dash"));
        }
    }
    @Test void receiverWidensVisionInsteadOfKeepingNarrowChaseView() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',3,"play_on",policy,false)) {
            b.hearTeammate(1,4,"o3_1");
            b.processFrame(frame(3,"((g r) 62.5 0) ((f c) 10 0) ((b) 6 0)"));
            assertTrue(out.views.contains("narrow"));
            b.hearTeammate(4,4,"p3");
            b.processFrame(frame(4,"((g r) 62.5 0) ((f c) 10 0) ((b) 6 0)"));
            assertEquals("normal",out.views.get(out.views.size()-1));
        }
    }
    @Test void missedReceiverDoesNotIgnoreNewOwnerAssignment() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=receiver(out)) {
            stationary(b,3);b.processFrame(frame(3,"((b) 2 0 -3 0)"));
            b.hearTeammate(5,4,"o4_2");
            out.actions.clear();stationary(b,6);b.processFrame(frame(6,""));
            assertTrue(out.actions.stream().noneMatch(a->a.startsWith("dash 100")));
        }
    }
}
