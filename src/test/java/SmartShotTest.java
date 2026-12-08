import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class SmartShotTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    private static VisualInfo frame(int t,String s) throws Exception {
        var v=new VisualInfo("(see "+t+" "+s+")");v.parse();return v;
    }
    private static String obj(String n,double x,double y) {
        return "(("+n+") "+Math.hypot(x,y)+" "+Math.toDegrees(Math.atan2(y,x))+") ";
    }
    private static String scene(char side,double x,double keeperX,double keeperY) {
        return obj(side=='l'?"g r":"g l",52.5-x,0)+obj("f c",-x,0)
            +"((b) 0.5 0)"+obj("p \"Other\" 1 goalie",keeperX-x,keeperY);
    }
    private static double component(String a,int n){return Double.parseDouble(a.split(" ")[n]);}
    @Test void choosesCornerAwayFromObservedGoalkeeperOnBothSides() throws Exception {
        for(char side:new char[]{'l','r'}) for(int sign:new int[]{-1,1}) {
            var out=new ReactionTest.Commands();
            try(var b=new JasonBrain(out,"Test",side,4,"play_on",policy,false)) {
                b.processFrame(frame(1,scene(side,25,49,sign*4)));
                assertEquals("kick",out.actions.get(0).split(" ")[0]);
                assertEquals(100,component(out.actions.get(0),1));
                assertTrue(sign*component(out.actions.get(0),2)<0,"Aim away from keeper rather than try centre first");
            }
        }
    }
    @Test void singleLateralTouchThenReevaluateAndShootOppositeKeeperMovement() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.processFrame(frame(1,scene('l',38,45,0)));
            assertTrue(component(out.actions.get(0),1)<20,"First action is a controlled touch");
            assertEquals(90,component(out.actions.get(0),2),.01);
            b.processFrame(frame(2,scene('l',38,45,.5)));
            b.processFrame(frame(3,scene('l',38,45,1)));
            assertEquals(1,out.actions.stream().filter(a->a.startsWith("kick")).count());
            b.processFrame(frame(4,scene('l',38,45,2)));
            String shot=out.actions.get(out.actions.size()-1);
            assertEquals("kick",shot.split(" ")[0]);assertEquals(100,component(shot,1));
            assertTrue(component(shot,2)<0);
            b.processFrame(frame(7,scene('l',38,45,0)));
            assertEquals(100,component(out.actions.get(out.actions.size()-1),1),"Do not loop into another feint");
        }
    }
    @Test void pressureOrOpenCornerAvoidsUnnecessaryFeint() throws Exception {
        for(boolean pressure:new boolean[]{false,true}) {
            var out=new ReactionTest.Commands();
            try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
                String s=scene('l',38,45,pressure?0:4);
                if(pressure)s+=obj("p \"Other\" 3",-3,0);
                b.processFrame(frame(1,s));
                assertEquals(100,component(out.actions.get(0),1),"Shoot promptly with pressure or an already open corner");
            }
        }
    }
    @Test void nearbySideMarkerCancelsFeint() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            // A marker beside the lateral touch makes delaying unsafe.
            b.processFrame(frame(1,scene('l',38,45,0)+obj("p \"Other\" 3",0,3)));
            assertEquals(100,component(out.actions.get(0),1),"A nearby marker cancels the feint entirely");
        }
    }
}
