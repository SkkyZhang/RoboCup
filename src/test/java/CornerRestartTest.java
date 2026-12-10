import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class CornerRestartTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    private static VisualInfo frame(int t,String s) throws Exception {
        var v=new VisualInfo("(see "+t+" "+s+")");v.parse();return v;
    }
    private static String obj(String n,double x,double y) {
        return "(("+n+") "+Math.hypot(x,y)+" "+Math.toDegrees(Math.atan2(y,x))+") ";
    }
    private static String fix(char side,double x,double y) {
        return obj(side=='l'?"g r":"g l",52.5-x,-y)+obj("f c",-x,-y);
    }
    @Test void allFourAttackingCornersHaveAnInfieldReleaseAndSecondTouchGuard() throws Exception {
        for(char side:new char[]{'l','r'}) for(int sign:new int[]{-1,1}) {
            var out=new ReactionTest.Commands();
            try(var b=new JasonBrain(out,"Test",side,5,"corner_kick_"+side,policy,false)) {
                b.hearTeammate(543,4,"o5_182");
                String scene=fix(side,51.1501,sign*32.7708)+obj("b",.3499,sign*.2292)
                    +obj("p \"Test\" 4",34-51.1501,sign*(18-32.7708));
                b.processFrame(frame(546,scene));
                assertTrue(out.radio.contains("\"q4\""));
                String[] a=out.actions.get(0).split(" ");
                assertEquals("kick",a[0],"Must release rather than scan forever at the corner");
                double angle=Math.toRadians(Double.parseDouble(a[2]));
                assertTrue(Math.cos(angle)<0,"Back into the field from the end line");
                assertTrue(sign*Math.sin(angle)<0,"Away from the touchline");
                assertTrue(Double.parseDouble(a[1])>50);
                b.hear(547,"play_on");b.processFrame(frame(547,scene));
                assertEquals(1,out.actions.stream().filter(x->x.startsWith("kick")).count());
            }
        }
    }
    @Test void blockedInfieldOutletsDoNotCauseBlindCornerKick() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',5,"corner_kick_l",policy,false)) {
            b.hearTeammate(543,4,"o5_182");
            String scene=fix('l',51.1501,32.7708)+obj("b",.3499,.2292);
            // A nearby obstacle covers all proposed inward corridors.
            scene+=obj("p \"Other\" 2",-2,-2);
            b.processFrame(frame(546,scene));
            assertTrue(out.actions.stream().noneMatch(x->x.startsWith("kick")));
        }
    }
    @Test void cornerReceiverMovesToAnInteriorStation() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"corner_kick_l",policy,false)) {
            b.hearTeammate(543,4,"o5_182");
            b.processFrame(frame(546,fix('l',38,24)+obj("b",13.5,9)));
            String[] a=out.actions.get(0).split(" ");
            assertEquals("dash",a[0]);
            double dir=Math.toRadians(Double.parseDouble(a[2]));
            assertTrue(Math.cos(dir)<0 && Math.sin(dir)<0,"Move away from both boundary lines");
        }
    }
}
