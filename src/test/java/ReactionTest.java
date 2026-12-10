import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Closed-loop motion tests and sensor sequences, not a full soccer physics engine. */
class ReactionTest {
    private final Path policy = Path.of(System.getProperty("robocup.root"), "agents/player.asl");
    static class Commands implements SendCommand {
        final List<String> actions = new ArrayList<>(), radio = new ArrayList<>(), views = new ArrayList<>();
        public void move(double x, double y) { actions.add("move " + x + " " + y); }
        public void turn(double a) { actions.add("turn " + a); }
        public void turn_neck(double a) { }
        public void dash(double p) { actions.add("dash " + p + " 0.0"); }
        public void dash(double p, double a) { actions.add("dash " + p + " " + a); }
        public void kick(double p, double a) { actions.add("kick " + p + " " + a); }
        public void catchBall(double a) { actions.add("catch " + a); }
        public void tackle(double p) { actions.add("tackle " + p); }
        public void say(String message) { radio.add(message); }
        public void changeView(String width, String quality) { views.add(width); }
        public void bye() { }
    }
    private JasonBrain brain(Commands out, int n) throws Exception {
        return new JasonBrain(out, "Test", 'l', n, "play_on", policy, false, n == 1);
    }
    private static VisualInfo frame(int time, String objects) throws Exception {
        VisualInfo v = new VisualInfo("(see " + time + " " + objects + ")"); v.parse(); return v;
    }
    private static String object(String name, double x, double y, double px, double py, double h) {
        double a = Math.toDegrees(Math.atan2(y - py, x - px)) - h;
        while (a > 180) a -= 360; while (a < -180) a += 360;
        return "((" + name + ") " + Math.hypot(x - px, y - py) + " " + a + ") ";
    }
    private static String located(double x, double y) {
        return object("g r",52.5,0,x,y,0) + object("f c",0,0,x,y,0);
    }
    private static boolean belief(JasonBrain b, String name) {
        for (var v : b.getTS().getAg().getBB()) if (v.getFunctor().equals(name)) return true;
        return false;
    }
    private static double component(String action, int i) { return Double.parseDouble(action.split(" ")[i]); }

    @Test void unknownOrientationDoesNotCreateEndlessSupportTurns() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out, 5)) {
            for (int t = 1; t <= 18; t++) b.processFrame(frame(t, "((b) 10 0)"));
            assertTrue(out.actions.isEmpty(), "A body-relative offset must not cause perpetual turn(32)");
        }
    }

    @Test void missingBallScanIsPacedInsteadOfTurningEveryFrame() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out, 5)) {
            for (int t = 1; t <= 9; t++) b.processFrame(frame(t, ""));
            assertEquals(3, out.actions.stream().filter(a -> a.startsWith("turn")).count());
        }
    }

    @Test void goalieMovesLaterallyBeforeAnyShotIsTaken() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out, 1)) {
            b.processFrame(frame(1, located(-50,0) + object("b", -28,16,-50,0,0)));
            assertTrue(out.actions.get(0).startsWith("dash"));
            assertTrue(component(out.actions.get(0),2) > 20, "Cover the ball side before a shot");
        }
    }

    @Test void goalieUsesFutureGoalCrossingInsteadOfChasingCurrentBallPosition() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out, 1)) {
            // Ball at (-42,4), moving (-2,0) per cycle. It will cross y=4.
            double d = Math.hypot(8,4), a = Math.atan2(4,8);
            double radial = -2 * Math.cos(a), angular = 8 / (d*d) * 180 / Math.PI;
            b.processFrame(frame(1, located(-50,0) + "((b) " + d + " " + Math.toDegrees(a)
                + " " + radial + " " + angular + ")"));
            assertTrue(belief(b,"goal_crossing"));
            assertEquals("dash",out.actions.get(0).split(" ")[0]);
            assertEquals(90,component(out.actions.get(0),2),0.01, "Move to y=4, not toward the ball at 26 degrees");
        }
    }

    @Test void oneLandmarkAfterPositionFixStillAllowsLegalCatch() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out, 1)) {
            b.processFrame(frame(1, located(-50,0) + "((b) 20 0)"));
            b.processFrame(frame(2, "((f c) 50 0) ((b) 0.9 10)"));
            assertEquals("catch 10.0",out.actions.get(out.actions.size()-1));
        }
    }

    @Test void oldHeadingDoesNotAuthoriseACatchAndForcesWiderVision() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out, 1)) {
            b.processFrame(frame(1, located(-50,0) + "((b) 10 0)"));
            assertTrue(out.views.contains("narrow"));
            b.processFrame(frame(6,"((f c) 50 0) ((b) 0.9 0)"));
            assertTrue(out.actions.stream().noneMatch(a -> a.startsWith("catch")));
            assertEquals("normal",out.views.get(out.views.size()-1));
        }
    }

    @Test void keeperCanSaveAfterDistributionOnceAnotherPlayerHasTouchedBall() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = new JasonBrain(out,"Test",'l',1,"free_kick_l",policy,false,true)) {
            b.processFrame(frame(1,located(-50,0) + "((b) 0.5 0) ((p \"Test\" 2) 12 20)"));
            b.hear(2,"play_on"); b.hearTeammate(3,2,"t2");
            b.processFrame(frame(3,located(-50,0) + "((b) 0.9 0)"));
            assertEquals("catch 0.0",out.actions.get(out.actions.size()-1));
        }
    }

    @Test void movingPlayerCompensatesTurnInertia() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,4)) {
            b.senseBody("(sense_body 1 (speed 0.8 0) (kick 0))");
            b.processFrame(frame(1,"((b) 10 50)"));
            assertEquals("turn 180.0",out.actions.get(0));
        }
    }

    @Test void nearbyBallToTheSideIsApproachedImmediatelyWithoutTurningFirst() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,4)) {
            b.processFrame(frame(1,"((b) 2 60)"));
            assertEquals("dash 100.0 60.0",out.actions.get(0));
        }
    }

    @Test void visibleRemoteOwnerDoesNotPreventImmediateLocalFirstTouch() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,5)) {
            b.processFrame(frame(1,"((b) 0.5 0) ((g r) 20 0) ((p \"Test\" 4) 10 0)"));
            assertTrue(out.actions.get(0).startsWith("kick 100.0"));
        }
    }

    @Test void equallyCloseOwnerKeepsPriorityAgainstLocalFirstTouchOverride() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,5)) {
            b.processFrame(frame(1,"((b) 0.5 0) ((g r) 20 0) ((p \"Test\" 4) 1 0)"));
            assertTrue(out.actions.stream().noneMatch(a -> a.startsWith("kick")));
        }
    }

    @Test void passReceiverIsNotForgottenAfterOneNarrowVisionFrame() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,4)) {
            b.processFrame(frame(1,located(0,0)+"((b) 10 0) ((p \"Test\" 5) 26 10) ((p \"Other\" 8) 50 25) ((p \"Other\" 9) 50 -25)"));
            b.processFrame(frame(2,located(0,0)+"((b) 0.5 0)"));
            assertTrue(belief(b,"teammate_memory"));
            assertTrue(out.radio.contains("\"p5\""));
            assertTrue(out.actions.stream().anyMatch(a -> a.startsWith("kick") && component(a,1)>70));
            b.processFrame(frame(6,located(0,0)+"((b) 10 0)"));
            assertFalse(belief(b,"teammate_memory"),"Memory must expire, not invent a permanent outlet");
        }
    }

    @Test void highProbabilityCloseContestUsesTackleButRespectsServerLockout() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,4)) {
            b.senseBody("(sense_body 1 (kick 0) (tackle (expires 0) (count 0)))");
            b.processFrame(frame(1,"((b) 1.5 0) ((p \"Other\" 2) 1.5 0)"));
            assertEquals("tackle 100.0",out.actions.get(0));
            b.senseBody("(sense_body 2 (kick 0) (tackle (expires 9) (count 1)))");
            b.processFrame(frame(2,"((b) 1.5 0) ((p \"Other\" 2) 1.5 0)"));
            assertEquals(1,out.actions.size(),"Do not waste a turn/dash while tackle immobilisation is active");
        }
    }

    @Test void distantOrSidewaysContestDoesNotAttemptLowProbabilityTackle() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,4)) {
            b.senseBody("(sense_body 1 (kick 0) (tackle (expires 0) (count 0)))");
            b.processFrame(frame(1,"((b) 1.5 45) ((p \"Other\" 2) 1.5 45)"));
            assertTrue(out.actions.stream().noneMatch(a -> a.startsWith("tackle")));
            assertTrue(out.actions.get(0).startsWith("dash"));
        }
    }

    @Test void longOutletIsInsideNormalVisionAndActuallyReceivesAFirmPass() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,4)) {
            double d = Math.hypot(24,10), a = Math.toDegrees(Math.atan2(10,24));
            assertTrue(Math.abs(a)<45);
            b.processFrame(frame(1,located(0,0)+" ((p \"Other\" 8) 50 25) ((p \"Other\" 9) 50 -25)"+"((b) 0.5 0) ((p \"Test\" 5) "+d+" "+a+")"));
            assertTrue(out.actions.get(0).startsWith("kick"));
            assertTrue(component(out.actions.get(0),1)>70);
            assertTrue(out.radio.contains("\"p5\""));
        }
    }

    @Test void conservativeSupportConvergesWithoutUnobservedDefensiveLine() throws Exception {
        Commands out = new Commands();
        double x=-12,y=6,h=0,vx=0,vy=0;
        try (JasonBrain b = brain(out,5)) {
            for (int t=1;t<=65;t++) {
                if(t % 3 == 0) b.hearTeammate(t-1,4,"o4_"+(t/3));
                double speed=Math.hypot(vx,vy);
                double direction=Math.toDegrees(Math.atan2(vy,vx))-h;
                b.senseBody("(sense_body "+t+" (speed "+speed+" "+direction+") (kick 0))");
                StringBuilder seen=new StringBuilder();
                String[] names={"g l","g r","f c","f c t","f c b","f p r c","f p r t","f p r b","f p l c"};
                double[][] points={{-52.5,0},{52.5,0},{0,0},{0,-34},{0,34},{36,0},{36,-20.16},{36,20.16},{-36,0}};
                for(int i=0;i<names.length;i++) {
                    double angle=Math.toDegrees(Math.atan2(points[i][1]-y,points[i][0]-x))-h;
                    angle=Math.IEEEremainder(angle,360);
                    if(Math.abs(angle)<=45) seen.append(object(names[i],points[i][0],points[i][1],x,y,h));
                }
                double ba=Math.IEEEremainder(Math.toDegrees(Math.atan2(-y,-x))-h,360);
                if(Math.abs(ba)<=45 || Math.hypot(x,y)<3) seen.append(object("b",0,0,x,y,h));
                int count=out.actions.size(); b.processFrame(frame(t,seen.toString()));
                if(out.actions.size()>count) {
                    String action=out.actions.get(count);
                    if(action.startsWith("turn")) h+=component(action,1)/(1+5*speed);
                    if(action.startsWith("dash")) {
                        double power=component(action,1), a=component(action,2);
                        a=Math.rint(a/45)*45; // bundled server's directional dash quantisation
                        double f=Math.abs(a)<=90 ? 1-0.6*Math.abs(a)/90 : 0.4+0.2*(Math.abs(a)-90)/90;
                        double r=Math.toRadians(h+a);
                        vx+=power*.006*f*Math.cos(r); vy+=power*.006*f*Math.sin(r);
                    }
                }
                double speedNow=Math.hypot(vx,vy);
                if(speedNow>1.05){vx*=1.05/speedNow;vy*=1.05/speedNow;}
                x+=vx; y+=vy; vx*=.4; vy*=.4;
            }
            assertTrue(Math.hypot(x+0.5,y-10)<3,"Support must settle behind the unknown offside line; final=("+x+","+y+")");
            assertTrue(out.actions.stream().filter(a->a.startsWith("turn")).count()<15,"No endless relative-heading oscillation");
        }
    }

    @Test void imminentShotJustBeyondCatchReachCanUseAHighChanceFootBlock() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,1)) {
            b.senseBody("(sense_body 1 (kick 0) (tackle (expires 0) (count 0)))");
            b.processFrame(frame(1,located(-50,0)+"((b) 1.4 0 -2 0)"));
            assertEquals("tackle 100.0",out.actions.get(0));
        }
    }

    @Test void receiverGrantIsPublishedAfterThreeCyclesWithoutOverlappingChasers() throws Exception {
        Commands captain=new Commands(), receiver=new Commands();
        try (JasonBrain a=brain(captain,4); JasonBrain b=brain(receiver,5)) {
            a.hearTeammate(1,5,"b40");
            a.processFrame(frame(1,"((b) 10 0)"));
            b.hearTeammate(1,4,"o5_1");
            b.processFrame(frame(2,"((b) 4 0)"));
            assertTrue(receiver.actions.isEmpty());
            captain.actions.clear();
            a.processFrame(frame(3,"((b) 10 0)"));
            b.processFrame(frame(3,"((b) 4 0)"));
            assertEquals("dash 100.0 0.0",receiver.actions.get(0));
            assertTrue(captain.actions.isEmpty());
        }
    }

    @Test void newVisibleCarrierOverridesAStaleIntendedPassRecipient() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,4)) {
            b.hearTeammate(1,3,"p5");
            b.processFrame(frame(1,"((b) 10 0) ((p \"Test\" 2) 10 0)"));
            assertEquals("\"o2_1\"",out.radio.get(0));
        }
    }

    @Test void captainTouchReportDoesNotStarveTheNextReceiverLease() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,4)) {
            b.senseBody("(sense_body 0 (kick 0))");
            b.senseBody("(sense_body 1 (kick 1))");
            b.processFrame(frame(1,"((b) 10 0)"));
            assertEquals("\"o4_1\"",out.radio.get(0));
            b.processFrame(frame(2,"((b) 10 0)"));
            assertEquals("\"t0\"",out.radio.get(1));
        }
    }

    @Test void firmPassLeadsARunningReceiverRatherThanAimingAtOldPosition() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,4)) {
            double angular=0.4/26*180/Math.PI;
            b.processFrame(frame(1,located(0,0)+" ((p \"Other\" 8) 50 25) ((p \"Other\" 9) 50 -25)"+"((b) 0.5 0) ((p \"Test\" 5) 26 0 0 "+angular+" 0 0)"));
            assertTrue(out.actions.get(0).startsWith("kick"));
            assertTrue(component(out.actions.get(0),1)>70);
            assertTrue(component(out.actions.get(0),2)>2 && component(out.actions.get(0),2)<4,"Use a bounded lead into the receiver's movement direction");
        }
    }

    @Test void angledCloseThreatKeepsBroadVisionInsteadOfHidingTheBall() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,1)) {
            b.processFrame(frame(1,located(-50,0)+"((b) 10 35)"));
            assertTrue(out.views.stream().noneMatch(v -> v.equals("narrow")));
        }
    }

    @Test void turningTheBodyDoesNotRotateExistingWorldVelocityInPositionPrediction() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,4)) {
            b.senseBody("(sense_body 1 (speed 0.4 0) (kick 0))");
            b.processFrame(frame(1,located(0,0)+"((b) 10 80)"));
            assertEquals("turn 180.0",out.actions.get(0)); // actual turn = 60 degrees at this speed
            b.processFrame(frame(2,"((b) 10 20)"));
            var p=b.getTS().getAg().getBB().getCandidateBeliefs(jason.asSyntax.ASSyntax.parseLiteral("field_position(X,Y)"),null).next();
            assertEquals(.4,((jason.asSyntax.NumberTerm)p.getTerm(0)).solve(),.001);
            assertEquals(0,((jason.asSyntax.NumberTerm)p.getTerm(1)).solve(),.001);
        }
    }

    @Test void twoObservedOpponentsProvideAConservativeOffsideBound() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,5)) {
            b.processFrame(frame(1,located(0,0)+"((b) 15 0)"
                +object("p \"Other\" 2",10,6,0,0,0)+object("p \"Other\" 3",10,-6,0,0,0)));
            assertTrue(belief(b,"opponent_line"));
            assertTrue(out.actions.get(0).startsWith("dash"));
            assertTrue(Math.abs(component(out.actions.get(0),2))>30,"Do not run 24 m beyond the ball without evidence that it is onside");
        }
    }

    @Test void missingGrantDoesNotReverseAnActiveChaserTowardSupport() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,2)) {
            b.hearTeammate(2,4,"o2_1");
            b.processFrame(frame(3, located(-9,0) + "((b) 8 0)"));
            assertEquals("dash 100.0 0.0",out.actions.get(0));
            b.processFrame(frame(6, located(-8,0) + "((b) 7 0)"));
            assertEquals(1,out.actions.size(),"An expired grant must not cause turn(180) and a homeward dash");
        }
    }

    @Test void assignedDefenderRecoversMidfieldBallAcrossOldHomeBoundary() throws Exception {
        Commands out = new Commands();
        double x=-12, vx=0;
        try (JasonBrain b = brain(out,2)) {
            for(int t=3;t<70;t++) {
                if(t%3==0) b.hearTeammate(t-1,4,"o2_"+(t/3));
                b.senseBody("(sense_body "+t+" (speed "+vx+" 0) (kick 0))");
                int before=out.actions.size();
                b.processFrame(frame(t,located(x,1.7868)+object("b",2.8132,1.7868,x,1.7868,0)));
                if(out.actions.size()>before) {
                    String a=out.actions.get(before);
                    if(a.startsWith("kick")) return;
                    assertFalse(a.startsWith("turn"),"Home boundary must not turn the assigned defender away");
                    if(a.startsWith("dash")) vx+=component(a,1)*.006*Math.cos(Math.toRadians(component(a,2)));
                }
                vx=Math.min(1.05,vx); x+=vx; vx*=.4;
            }
            fail("The assigned defender never reached the stationary midfield ball; x="+x);
        }
    }

    @Test void smallDistanceNoiseDoesNotSwapChasersButClearAdvantageDoes() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,4)) {
            b.processFrame(frame(1,"((b) 12 0) ((p \"Test\" 2) 2 0)"));
            assertEquals("\"o2_1\"",out.radio.get(0));
            b.processFrame(frame(3,"((b) 10 0) ((p \"Test\" 2) 20.5 0)"));
            assertEquals("\"o2_2\"",out.radio.get(out.radio.size()-1));
            b.processFrame(frame(6,"((b) 4 0) ((p \"Test\" 2) 14.5 0)"));
            assertEquals("\"o4_3\"",out.radio.get(out.radio.size()-1));
        }
    }

    @Test void playerBrakesAwayVelocityBeforeTurningToLooseBall() throws Exception {
        Commands out = new Commands();
        try (JasonBrain b = brain(out,4)) {
            b.senseBody("(sense_body 1 (speed 0.4 0) (kick 0))");
            b.processFrame(frame(1,"((b) 8 180)"));
            assertTrue(out.actions.get(0).startsWith("dash 100.0"));
            assertEquals(180,Math.abs(component(out.actions.get(0),2)),0.001);
        }
    }

    private double passPower(double distance, double radial, double angular, boolean pressure) throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,4)) {
            b.senseBody("(sense_body 1 (speed 0 0) (kick 0))");
            b.processFrame(frame(1,"((b) 0.5 0 "+radial+" "+angular+") ((g r) 45 0) ((p \"Other\" 8) 50 25) ((p \"Other\" 9) 50 -25) ((p \"Test\" 5) "+distance+" 0)"
                +(pressure?" ((p \"Other\" 2) 4 90)":"")));
            assertTrue(out.radio.contains("\"p5\""));
            return component(out.actions.get(0),1);
        }
    }

    @Test void passPowerVariesContinuouslyWithDistanceExistingSpeedAndPressure() throws Exception {
        double shortPass=passPower(10,0,0,false), longPass=passPower(30,0,0,false);
        assertTrue(longPass>shortPass+30);
        assertTrue(Math.abs(passPower(22.1,0,0,false)-passPower(21.9,0,0,false))<2,"No arbitrary jump at 22m");
        double still=passPower(20,0,0,false);
        assertTrue(passPower(20,1,0,false)<still-25,"Do not add the same impulse to an already travelling ball");
        assertTrue(passPower(20,0,0,true)>still+10,"Pressure requires faster arrival");
    }

    @Test void kickCancelsSidewaysBallVelocityInsteadOfSendingPassWide() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,4)) {
            b.senseBody("(sense_body 1 (speed 0 0) (kick 0))");
            b.processFrame(frame(1,"((b) 0.5 0 0 40) ((g r) 45 0) ((p \"Test\" 5) 20 0)"));
            String a=out.actions.get(0);
            assertTrue(a.startsWith("kick"));
            assertTrue(component(a,2)<-5,"Kick against the observed lateral component");
            double effectiveRate=.027*(1-.25*(.5-.3-.085)/.7);
            double resultingY=.5*Math.toRadians(40)+component(a,1)*effectiveRate*Math.sin(Math.toRadians(component(a,2)));
            assertEquals(0,resultingY,.001);
        }
    }

    @Test void kickoffWaitsForVerifiedReceiverInsteadOfBlindTimeoutRelease() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=new JasonBrain(out,"Test",'l',4,"kick_off_l",policy,false)) {
            for(int t=1;t<=23;t++) b.processFrame(frame(t,located(0,0)+"((b) 0.5 0)"));
            assertTrue(out.actions.stream().noneMatch(a->a.startsWith("kick")));
            assertFalse(belief(b,"restart_touch_blocked"));
        }
    }

    @Test void nearbySidewaysThreatIsInterceptedWithoutTurningFirst() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,1)) {
            b.processFrame(frame(1,located(-49,0)+"((b) 3 110)"));
            assertEquals("dash 100.0 110.0",out.actions.get(0));
        }
    }

    @Test void distributionWaitMarkerCannotBlockNewSidewaysCatch() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,1)) {
            b.processFrame(frame(1,located(-49,0)+"((b) 0.9 0)"));
            assertEquals("catch 0.0",out.actions.get(0));
            b.processFrame(frame(6,located(-49,0)+"((b) 0.9 100 -1 0)"));
            assertEquals("catch 100.0",out.actions.get(out.actions.size()-1));
        }
    }

    @Test void lostShotKeepsSaveDestinationThenExpiresInsteadOfSpinning() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,1)) {
            double d=Math.hypot(8,4), a=Math.atan2(4,8);
            b.processFrame(frame(1,located(-50,0)+"((b) "+d+" "+Math.toDegrees(a)+" "+(-2*Math.cos(a))+" "+(8/(d*d)*180/Math.PI)+")"));
            b.processFrame(frame(2,located(-50,0)));
            assertEquals("dash 100.0 90.0",out.actions.get(out.actions.size()-1));
            b.processFrame(frame(6,located(-50,0)));
            assertEquals("turn 40.0",out.actions.get(out.actions.size()-1),"Expired prediction must not drive blindly forever");
        }
    }

    @Test void lostShotAndLostPoseHoldBrieflyWithoutBlindTurnOrDash() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=brain(out,1)) {
            double d=Math.hypot(8,4), a=Math.atan2(4,8);
            b.processFrame(frame(1,located(-50,0)+"((b) "+d+" "+Math.toDegrees(a)+" "+(-2*Math.cos(a))+" "+(8/(d*d)*180/Math.PI)+")"));
            int count=out.actions.size();
            b.processFrame(frame(2,""));
            assertEquals(count,out.actions.size());
        }
    }

    @Test void rightSideKeeperCanCatchBehindBodyWithoutFacingBallFirst() throws Exception {
        Commands out=new Commands();
        try(JasonBrain b=new JasonBrain(out,"Test",'r',1,"play_on",policy,false,true)) {
            b.processFrame(frame(1,object("g l",-52.5,0,49,0,180)+object("f c",0,0,49,0,180)+"((b) 0.9 -120)"));
            assertEquals("catch -120.0",out.actions.get(0));
        }
    }

}
