import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
class PassSafetyTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    private static VisualInfo frame(int t,String s) throws Exception {
        var v=new VisualInfo("(see "+t+" "+s+")");v.parse();return v;
    }
    private static String obj(String n,double x,double y) {
        return "(("+n+") "+Math.hypot(x,y)+" "+Math.toDegrees(Math.atan2(y,x))+") ";
    }
    private static String fix(){return "((g r) 92.5 0) ((f c) 40 0) ";}
    @Test void clearStaticLaneIsRejectedWhenOpponentCanReachItDuringFlight() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.processFrame(frame(1,fix()+"((b) 0.5 0)"+obj("p \"Test\" 5",20,0)
                +obj("p \"Other\" 2",10,4)+obj("p \"Test\" 3",10,-12)));
            assertTrue(out.radio.contains("\"p3\""),"Choose the safe diagonal receiver instead of the interceptable forward pass");
            assertFalse(out.radio.contains("\"p5\""));
        }
    }
    @Test void safeForwardPassRemainsAvailable() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.processFrame(frame(1,fix()+"((b) 0.5 0)"+obj("p \"Test\" 5",20,0)+obj("p \"Other\" 2",10,15)));
            assertTrue(out.radio.contains("\"p5\""));
        }
    }
    @Test void restartTimeoutDoesNotInventAReceiver() throws Exception {
        for(String mode:new String[]{"free_kick_l","goal_kick_l","corner_kick_l"}) {
            var out=new ReactionTest.Commands();
            try(var b=new JasonBrain(out,"Test",'l',1,mode,policy,false,true)) {
                b.processFrame(frame(30,fix()+"((b) 0.5 0)"));
                assertTrue(out.actions.stream().noneMatch(a->a.startsWith("kick")),mode);
                assertTrue(out.radio.stream().noneMatch(a->a.startsWith("\"q")),mode);
            }
        }
    }
    @Test void receiverMissingForTwoCyclesCannotBeUsedForPass() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.processFrame(frame(1,fix()+"((b) 5 0)"+obj("p \"Test\" 5",12,0)));
            b.processFrame(frame(3,fix()+"((b) 0.5 0)"));
            assertFalse(out.radio.contains("\"p5\""));
        }
    }
}
