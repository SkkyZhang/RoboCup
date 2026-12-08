import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class NeckObservationTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    static class Commands extends ReactionTest.Commands {
        final List<Double> necks=new ArrayList<>();
        public void turn_neck(double a){necks.add(a);}
    }
    private static VisualInfo frame(int t,String s) throws Exception {
        var v=new VisualInfo("(see "+t+" "+s+")");v.parse();return v;
    }
    private static String obj(String n,double x,double y,double neck) {
        double a=Math.toDegrees(Math.atan2(y,x))-neck;
        a=Math.toDegrees(Math.atan2(Math.sin(Math.toRadians(a)),Math.cos(Math.toRadians(a))));
        return "(("+n+") "+Math.hypot(x,y)+" "+a+") ";
    }
    private static String fix(double x,double y,double neck) {
        return obj("g r",52.5-x,-y,neck)+obj("f c",-x,-y,neck);
    }
    private static String body(int t,double neck,double speed,double dir) {
        return "(sense_body "+t+" (head_angle "+neck+") (speed "+speed+" "+dir+") (kick 0))";
    }
    private static double belief(JasonBrain b,String name,int index) throws Exception {
        for(var v:b.getTS().getAg().getBB()) if(v.getFunctor().equals(name))
            return ((jason.asSyntax.NumberTerm)v.getTerm(index)).solve();
        throw new AssertionError("Missing "+name);
    }
    @Test void dashAndNeckCanCoexistWithoutMutatingRawVisualPacket() throws Exception {
        var out=new Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.senseBody(body(1,30,0,0));
            var raw=frame(1,"((b) 3 20)");b.processFrame(raw);
            assertEquals("dash 100.0 50.0",out.actions.get(0));
            assertEquals(1,out.necks.size());
            assertEquals(20,out.necks.get(0),.001);
            assertEquals(20,raw.m_objects.get(0).m_direction);
            assertEquals(50,belief(b,"ball",1),.001);
        }
    }
    @Test void landmarkPoseAndVelocityRemainBodyRelativeWithTurnedNeck() throws Exception {
        var out=new Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.senseBody(body(1,30,1,-30));
            b.processFrame(frame(1,fix(-10,5,30)+"((b) 5 -30 -1 0)"));
            assertEquals(-10,belief(b,"field_position",0),.01);
            assertEquals(5,belief(b,"field_position",1),.01);
            assertEquals(1,belief(b,"self_velocity",0),.001);
            assertEquals(0,belief(b,"self_velocity",1),.001);
            assertEquals(0,belief(b,"ball_velocity",0),.001);
        }
    }
    @Test void neckSweepUsesOnlyOneBodyTurnInTenCycles() throws Exception {
        var out=new Commands();double neck=0;
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            for(int t=1;t<=10;t++) {
                b.senseBody(body(t,neck,0,0));int count=out.necks.size();
                b.processFrame(frame(t,""));
                if(out.necks.size()>count)neck+=out.necks.get(out.necks.size()-1);
                assertTrue(neck>=-90 && neck<=90);
            }
            assertEquals(List.of("turn 100.0"),out.actions);
            assertEquals(List.of(70.0,-140.0,70.0),out.necks);
        }
    }
    @Test void nonReceiverPursuesBrieflyMissingBallButNeverKicksMemory() throws Exception {
        var out=new Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.processFrame(frame(1,"((b) 3 10)"));
            b.processFrame(frame(2,""));
            assertEquals(List.of("dash 100.0 10.0","dash 100.0 10.0"),out.actions);
            b.processFrame(frame(5,""));
            assertTrue(out.actions.get(2).startsWith("turn"));
            assertTrue(out.actions.stream().noneMatch(a->a.startsWith("kick")));
        }
    }
    @Test void keeperCatchesUsingBodyBearingWhileLookingSideways() throws Exception {
        var out=new Commands();
        try(var b=new JasonBrain(out,"Test",'l',1,"play_on",policy,false,true)) {
            b.senseBody(body(1,45,0,0));
            b.processFrame(frame(1,fix(-49,3,45)+"((b) 0.8 -15)"));
            assertEquals("catch 30.0",out.actions.get(0));
            assertEquals(1,out.necks.size());
            assertEquals(-15,out.necks.get(0),.001);
        }
    }
    @Test void newerBodyPacketCannotRotateAnOlderVisualFrame() throws Exception {
        var out=new Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.senseBody(body(1,20,0,0));b.senseBody(body(3,60,0,0));
            b.processFrame(frame(2,"((b) 3 0)"));
            assertEquals(20,belief(b,"ball",1),.001);
        }
    }
    @Test void gazeCompensatesForBodyTurnInSameCycle() throws Exception {
        var out=new Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",policy,false)) {
            b.senseBody(body(1,30,0,0));
            b.processFrame(frame(1,"((b) 10 90)"));
            assertEquals("turn 120.0",out.actions.get(0));
            assertEquals(-30,out.necks.get(0),.001);
        }
    }
    @Test void kickoffFindsRearReceiverWithoutGazeConflictOrSearchReset() throws Exception {
        var out=new Commands();double neck=0,heading=0;
        double x=-.7765,y=-.3276;
        try(var b=new JasonBrain(out,"Test",'l',4,"kick_off_l",policy,false)) {
            for(int t=1;t<=30;t++) {
                b.senseBody(body(t,neck,0,0));
                StringBuilder scene=new StringBuilder(obj("b",-x,-y,heading+neck));
                String[] names={"g r","g l","f c t","f c b","p \"Test\" 2","p \"Test\" 3"};
                double[][] points={{52.5,0},{-52.5,0},{0,-34},{0,34},{-12.9232,-10.5857},{-12.9671,10.5477}};
                for(int n=0;n<names.length;n++) {
                    double dx=points[n][0]-x,dy=points[n][1]-y;
                    double a=Math.toRadians(Math.toDegrees(Math.atan2(dy,dx))-heading-neck);
                    double visibleAngle=Math.toDegrees(Math.atan2(Math.sin(a),Math.cos(a)));
                    if(Math.abs(visibleAngle)<=45)scene.append(obj(names[n],dx,dy,heading+neck));
                }
                int actions=out.actions.size(),looks=out.necks.size(),radios=out.radio.size();
                b.processFrame(frame(t,scene.toString()));
                assertTrue(out.necks.size()-looks<=1,"Only one neck action in a frame");
                assertTrue(out.radio.size()>radios,"Gaze must not abort captain coordination");
                if(out.necks.size()>looks)neck+=out.necks.get(out.necks.size()-1);
                if(out.actions.size()>actions) {
                    String a=out.actions.get(out.actions.size()-1);
                    if(a.startsWith("kick")) {
                        assertTrue(out.radio.contains("\"q2\"")||out.radio.contains("\"q3\""));
                        return;
                    }
                    if(a.startsWith("turn"))heading+=Double.parseDouble(a.split(" ")[1]);
                }
            }
            fail("Kick-off stayed frozen instead of finding a rear receiver");
        }
    }
}
