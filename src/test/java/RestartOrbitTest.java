import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class RestartOrbitTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    private static VisualInfo frame(int t,String s) throws Exception {
        VisualInfo v=new VisualInfo("(see "+t+" "+s+")");v.parse();return v;
    }
    private static String obj(String name,double x,double y) {
        return "(("+name+") "+Math.hypot(x,y)+" "+Math.toDegrees(Math.atan2(y,x))+") ";
    }
    private static String fix(double x,double y) {
        return obj("g r",52.5-x,-y)+obj("f c",-x,-y);
    }
    @Test void closeSupporterExitsBallSpaceInsteadOfOrbiting() throws Exception {
        var out=new ReactionTest.Commands();
        double bx=-43.7346,by=-1.2873,x=-44.3843,y=-.5672,vx=0,vy=0;
        try(var b=new JasonBrain(out,"Test",'l',3,"goal_kick_l",policy,false)) {
            for(int t=1;t<=15;t++) {
                double old=Math.hypot(x-bx,y-by);
                b.processFrame(frame(t,fix(x,y)+obj("b",bx-x,by-y)));
                String[] action=out.actions.get(out.actions.size()-1).split(" ");
                assertEquals("dash",action[0],"Near-ball retreat must not turn or search");
                double a=Math.toRadians(Math.rint(Double.parseDouble(action[2])/45)*45);
                double rate=Math.abs(a)<=Math.PI/2?1-.6*Math.abs(a)/(Math.PI/2):.4+.2*(Math.abs(a)-Math.PI/2)/(Math.PI/2);
                vx+=Double.parseDouble(action[1])*.006*rate*Math.cos(a);
                vy+=Double.parseDouble(action[1])*.006*rate*Math.sin(a);
                x+=vx;y+=vy;vx*=.4;vy*=.4;
                double distance=Math.hypot(x-bx,y-by);
                assertTrue(distance>old,"Every retreat step must increase separation");
                if(distance>=3)return;
            }
            fail("Supporter remained trapped circling the ball");
        }
    }
    @Test void opponentRestartRetreatUsesTranslationInsteadOfRepeatedHalfTurns() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',3,"indirect_free_kick_r",policy,false)) {
            b.processFrame(frame(1,"((b) 2 0)"));
            assertEquals("dash 60.0 180.0",out.actions.get(0));
        }
    }
    @Test void goalKickRejectsInsideAreaReceiverAndAcceptsOutsideOutlet() throws Exception {
        for(double receiverX:new double[]{-44,-25}) {
            var out=new ReactionTest.Commands();
            try(var b=new JasonBrain(out,"Test",'l',1,"goal_kick_l",policy,false,true)) {
                b.processFrame(frame(1,fix(-46,-9)+"((b) 0.5 0)"+obj("p \"Test\" 3",receiverX+46,9)));
                assertEquals(receiverX==-25,out.radio.contains("\"q3\""));
            }
        }
    }
    @Test void goalKickToRealReceiverHasEnoughTravelToExitPenaltyArea() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',1,"goal_kick_l",policy,false,true)) {
            b.processFrame(frame(21,fix(-50,0)+"((b) 0.5 0) ((p \"Test\" 4) 25 0)"));
            String[] action=out.actions.get(0).split(" ");
            assertEquals("kick",action[0]);
            double speed=Double.parseDouble(action[1])*.027*(1-.25*(.5-.3-.085)/.7);
            double x=-49.5;
            for(int t=0;t<20;t++){x+=speed;speed*=.94;}
            assertTrue(x>-36,"Goal kick must leave the penalty area before coming to rest");
            b.processFrame(frame(22,fix(-50,0)+"((b) 0.5 0)"));
            assertEquals(1,out.actions.stream().filter(a->a.startsWith("kick")).count(),"Keep second-touch protection");
        }
    }
}
