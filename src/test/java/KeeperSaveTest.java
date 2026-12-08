import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class KeeperSaveTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    private static VisualInfo frame(int t,String s) throws Exception {
        var v=new VisualInfo("(see "+t+" "+s+")");v.parse();return v;
    }
    private static String obj(String n,double x,double y) {
        return "(("+n+") "+Math.hypot(x,y)+" "+Math.toDegrees(Math.atan2(y,x))+") ";
    }
    private static String scene(double px,double py,double bx,double by,double vx,double vy) {
        double x=bx-px,y=by-py,d=Math.hypot(x,y);
        return obj("g r",52.5-px,-py)+obj("f c",-px,-py)+"((b) "+d+" "
            +Math.toDegrees(Math.atan2(y,x))+" "+((x*vx+y*vy)/d)+" "
            +Math.toDegrees((x*vy-y*vx)/(d*d))+")";
    }
    private JasonBrain brain(ReactionTest.Commands out) throws Exception {
        var b=new JasonBrain(out,"Test",'l',1,"play_on",policy,false,true);
        b.senseBody("(sense_body 1 (speed 0 0) (kick 0))");return b;
    }
    private static double angle(String action){return Double.parseDouble(action.split(" ")[2]);}
    @Test void rollingBallIsMetAheadOfItsCurrentPosition() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out)) {
            b.processFrame(frame(1,scene(-49,0,-44,3,-.4,0)));
            assertTrue(out.actions.get(0).startsWith("dash"));
            assertTrue(angle(out.actions.get(0))>Math.toDegrees(Math.atan2(3,5))+5,
                "Meet the trajectory instead of chasing the current ball position");
        }
    }
    @Test void ballAlreadyBehindCoverLineStillGetsImmediateRecovery() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out)) {
            b.processFrame(frame(1,scene(-49,0,-50,1,-.3,0)));
            assertTrue(out.actions.get(0).startsWith("dash"));
            assertTrue(angle(out.actions.get(0))>135,"Recover toward the rolling ball behind the keeper");
        }
    }
    @Test void smallCoverCorrectionDoesNotUseFullPower() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out)) {
            b.processFrame(frame(1,scene(-49,.6,-20,0,0,0)));
            String[] a=out.actions.get(0).split(" ");
            assertEquals("dash",a[0]);
            assertTrue(Double.parseDouble(a[1])<65);
        }
    }
    @Test void postBoundShotIsNotClippedTooFarTowardGoalCentre() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out)) {
            b.processFrame(frame(1,scene(-49.5,5.7,-45,7,-1,-.02)));
            assertTrue(out.actions.get(0).startsWith("dash"));
            assertTrue(angle(out.actions.get(0))<120,"Cover the shot near the post, not y=6.2");
        }
    }
    @Test void legalCatchStillPreemptsSlowBallPrediction() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out)) {
            b.processFrame(frame(1,scene(-49,0,-49,1,-.2,0)));
            assertTrue(out.actions.get(0).startsWith("catch"));
        }
    }
    @Test void catchCooldownUsesFeetInsteadOfScanningPastIncomingBall() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out)) {
            b.processFrame(frame(1,scene(-49,0,-48.2,0,-.2,0)));
            assertTrue(out.actions.get(0).startsWith("catch"));
            b.senseBody("(sense_body 2 (speed 0 0) (kick 0))");
            b.processFrame(frame(2,scene(-49,0,-48.2,0,-.2,0)));
            assertTrue(out.actions.get(1).startsWith("kick"),"Incoming ball must not trigger outlet scanning during catch cooldown");
        }
    }
    @Test void goalKickGuardAllowsRecoveryButBlocksContactUntilAnotherTouch() throws Exception {
        for(char side:new char[]{'l','r'}) {
            var out=new ReactionTest.Commands();
            try(var b=new JasonBrain(out,"Test",side,1,"goal_kick_"+side,policy,false,true)) {
                String anchors=obj(side=='l'?"g r":"g l",100.48,8.9842)+obj("f c",47.98,8.9842);
                b.processFrame(frame(229,anchors+obj("b",.98,-.1758)+obj("p \"Test\" 3",17.98,8.9842)));
                assertTrue(out.actions.get(0).startsWith("kick"));
                b.hear(237,"play_on");
                anchors=obj(side=='l'?"g r":"g l",100.3532,9.0338)+obj("f c",47.8532,9.0338);
                b.processFrame(frame(237,anchors+obj("b",12.3738,2.3629)));
                assertTrue(out.actions.get(1).startsWith("dash"),"Second-touch guard must not freeze keeper at goal-kick location");
                assertTrue(angle(out.actions.get(1))>45 && angle(out.actions.get(1))<135,"Recover laterally toward the middle");
                b.processFrame(frame(238,anchors+"((b) 0.5 0)"));
                assertEquals(1,out.actions.stream().filter(a->a.startsWith("kick")||a.startsWith("catch")).count());
                b.hearTeammate(240,3,"t239");
                b.processFrame(frame(240,anchors+"((b) 0.5 0)"));
                assertTrue(out.actions.get(out.actions.size()-1).startsWith("catch"),"Confirmed other touch must restore saving");
            }
        }
    }
    @Test void lostBallDoesNotLeaveKeeperParkedBesidePost() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out)) {
            b.processFrame(frame(1,obj("g r",101.5,-9)+obj("f c",49,-9)));
            assertTrue(out.actions.get(0).startsWith("dash"));
            assertEquals(-90,angle(out.actions.get(0)),.01);
        }
    }
}
