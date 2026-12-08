import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class KickoffTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    private static VisualInfo frame(int t,String s) throws Exception {
        var v=new VisualInfo("(see "+t+" "+s+")");v.parse();return v;
    }
    private static String obj(String n,double x,double y) {
        return "(("+n+") "+Math.hypot(x,y)+" "+Math.toDegrees(Math.atan2(y,x))+") ";
    }
    private static String fix(char side,double x,double y) {
        // Same body-relative geometry, mirrored across both world axes for right.
        return obj(side=='l'?"g r":"g l",52.5-x,-y)+obj("f c",-x,-y);
    }
    @Test void captainBackPassesToDefenderOnBothSidesAndCannotTouchTwice() throws Exception {
        for(char side:new char[]{'l','r'}) {
            var out=new ReactionTest.Commands();
            try(var b=new JasonBrain(out,"Test",side,4,"kick_off_"+side,policy,false)) {
                b.processFrame(frame(1,fix(side,-.5,0)+"((b) 0.5 0)"
                    +obj("p \"Test\" 2",-11.5,-10)+obj("p \"Test\" 3",-11.5,10)
                    +obj("p \"Test\" 5",-5.5,18)));
                assertTrue(out.radio.contains("\"q2\""));
                String[] a=out.actions.get(0).split(" ");
                assertEquals("kick",a[0]);
                assertTrue(Double.parseDouble(a[1])>50,"Distance-based pass must travel to the defender");
                assertTrue(Math.abs(Double.parseDouble(a[2]))>90,"Pass backwards");
                b.hear(2,"play_on");
                b.processFrame(frame(2,fix(side,-.5,0)+"((b) 0.5 0)"));
                b.processFrame(frame(25,fix(side,-.5,0)+"((b) 0.5 0)"));
                assertEquals(1,out.actions.stream().filter(x->x.startsWith("kick")).count());
            }
        }
    }
    @Test void nonTakerCannotKickEvenWithTheChaseLease() throws Exception {
        for(int n:new int[]{1,2,3,5}) {
            var out=new ReactionTest.Commands();
            try(var b=new JasonBrain(out,"Test",'l',n,"kick_off_l",policy,false)) {
                b.hearTeammate(1,4,"o"+n+"_1");
                b.processFrame(frame(3,fix('l',-.5,0)+"((b) 0.5 0)"));
                assertTrue(out.actions.stream().noneMatch(a->a.startsWith("kick")));
                assertTrue(out.actions.stream().anyMatch(a->a.startsWith("dash")||a.startsWith("turn")));
            }
        }
    }
    @Test void receiverMeetsPassBeforeMissingLeaseIsDelivered() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',2,"kick_off_l",policy,false)) {
            b.processFrame(frame(3,fix('l',-12,-10)+obj("b",12,10)));
            b.hearTeammate(3,4,"q2");b.hear(4,"play_on");out.actions.clear();
            b.processFrame(frame(4,fix('l',-12,-10)+"((b) 8 20)"));
            assertEquals("dash 100.0 20.0",out.actions.get(0));
        }
    }
    @Test void markedDefenderIsSkippedAndForwardStrikerIsNotAnOutlet() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"kick_off_l",policy,false)) {
            b.processFrame(frame(1,fix('l',-.5,0)+"((b) 0.5 0)"
                +obj("p \"Test\" 2",-11.5,-10)+obj("p \"Other\" 3",-11,-10)
                +obj("p \"Test\" 3",-11.5,10)+obj("p \"Test\" 5",5,2)));
            assertTrue(out.radio.contains("\"q3\""));
        }
    }
}
