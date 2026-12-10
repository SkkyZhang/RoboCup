import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class OffsideRecoveryTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    private JasonBrain brain(ReactionTest.Commands out, char side, int n) throws Exception {
        return new JasonBrain(out,"Test",side,n,"play_on",policy,false);
    }
    private static VisualInfo frame(int t,String objects) throws Exception {
        VisualInfo v=new VisualInfo("(see "+t+" "+objects+")");v.parse();return v;
    }
    // Coordinates below use the attacking frame for both sides; bodies face goal.
    private static String obj(String name,double x,double y) {
        return "(("+name+") "+Math.hypot(x,y)+" "+Math.toDegrees(Math.atan2(y,x))+") ";
    }
    private static String fix(char side) {
        return obj(side=='l'?"g r":"g l",52.5,0)+obj("f c",0,0);
    }
    private static String defenders(double x) {
        return obj("p \"Other\" 2",x,20)+obj("p \"Other\" 3",x,-20);
    }
    private static boolean passed(ReactionTest.Commands o,int n) {return o.radio.contains("\"p"+n+"\"");}

    @Test void forwardReceiverMustBeBehindObservedLineOnBothSides() throws Exception {
        for(char side:new char[]{'l','r'}) for(double receiver:new double[]{15,25}) {
            var out=new ReactionTest.Commands();
            try(var b=brain(out,side,4)) {
                b.processFrame(frame(1,fix(side)+"((b) 0.5 0)"+defenders(20)+obj("p \"Test\" 5",receiver,0)));
                assertEquals(receiver==15,passed(out,5),"Receiver="+receiver+", side="+side);
            }
        }
    }

    @Test void unknownDefendersDoNotAuthoriseForwardPassButBackwardOutletWorks() throws Exception {
        for(double receiver:new double[]{15,-10}) {
            var out=new ReactionTest.Commands();
            try(var b=brain(out,'l',4)) {
                b.processFrame(frame(1,fix('l')+"((b) 0.5 0)"+obj("p \"Test\" 5",receiver,0)));
                assertEquals(receiver<0,passed(out,5));
            }
        }
    }

    @Test void oneOpponentCannotCountAsTwoDefendersWithoutLocalisation() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out,'l',4)) {
            b.processFrame(frame(1,"((g r) 50 0) ((b) 0.5 0) ((p \"Test\" 5) 10 0) ((p \"Other\" 2) 35 30)"));
            assertFalse(passed(out,5));
        }
    }

    @Test void exemptionAppliesToThrowInButNotFreeKick() throws Exception {
        for(String mode:new String[]{"kick_in_l","free_kick_l"}) {
            var out=new ReactionTest.Commands();
            try(var b=new JasonBrain(out,"Test",'l',4,mode,policy,false)) {
                b.processFrame(frame(1,fix('l')+"((b) 0.5 0)"+defenders(8)+obj("p \"Test\" 5",15,0)));
                assertEquals(mode.equals("kick_in_l"),out.radio.contains("\"q5\""));
            }
        }
    }

    @Test void unidentifiedUniformsStillConstrainOffsideLine() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out,'l',4)) {
            b.processFrame(frame(1,fix('l')+"((b) 0.5 0)"+obj("p \"Other\"",10,20)+obj("p \"Other\"",11,-20)+obj("p \"Test\" 5",20,0)));
            assertFalse(passed(out,5));
        }
    }

    @Test void supportStaysBehindBallWhenDefensiveLineIsUnknown() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out,'l',5)) {
            b.processFrame(frame(1,fix('l')+"((b) 5 0)"));
            String[] action=out.actions.get(0).split(" ");
            assertEquals("dash",action[0]);
            assertTrue(Double.parseDouble(action[2])>60,"Do not blindly run 24 m ahead");
        }
    }

    @Test void captainImmediatelyRecoversBallNearHimInsteadOfWaitingForThree() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out,'l',4)) {
            b.processFrame(frame(1,"((b) 20 0) ((p \"Test\" 3) 18 0)"));
            assertEquals("\"o3_1\"",out.radio.get(0));
            out.actions.clear();
            b.processFrame(frame(3,"((b) 3 0) ((p \"Other\" 4) 3.8 0 k) ((p \"Test\" 3) 14 0)"));
            assertEquals("dash 100.0 0.0",out.actions.get(0));
            assertEquals("\"o4_2\"",out.radio.get(out.radio.size()-1));
        }
    }

    @Test void oldChaserYieldsToClearlyNearerVisibleTeammate() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out,'l',3)) {
            b.hearTeammate(2,4,"o3_1");
            b.processFrame(frame(3,"((b) 11 0) ((p \"Test\" 4) 8 0)"));
            assertTrue(out.actions.stream().noneMatch(a->a.startsWith("dash 100")));
        }
    }

    @Test void equalDistanceStillKeepsExistingChaser() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out,'l',4)) {
            b.processFrame(frame(1,"((b) 20 0) ((p \"Test\" 3) 18 0)"));
            out.actions.clear();
            b.processFrame(frame(3,"((b) 3 0) ((p \"Test\" 3) 6 0)"));
            assertTrue(out.actions.stream().noneMatch(a->a.startsWith("dash 100")));
        }
    }

    @Test void ballAtFeetCanBePlayedWithRemoteOrMissingOwner() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out,'l',5)) {
            b.hearTeammate(2,4,"o3_1");
            b.processFrame(frame(3,"((b) 0.5 0) ((g r) 20 0)"));
            assertEquals("kick 100.0 0.0",out.actions.get(0));
        }
    }

    @Test void stalePassRecipientDoesNotOverrideCloserNewRecovery() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=brain(out,'l',4)) {
            b.hearTeammate(1,2,"p3");
            b.processFrame(frame(1,"((b) 3 0) ((p \"Test\" 3) 18 0)"));
            assertEquals("\"o4_1\"",out.radio.get(out.radio.size()-1));
        }
    }
}
