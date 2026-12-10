import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class EmptyVisionTest {
    private final Path policy=Path.of(System.getProperty("robocup.root"),"agents/player.asl");
    @Test void bareEmptySeeIsAValidFrameAndRemovesOldObjects() throws Exception {
        var v=new VisualInfo("(see 1009 ((b) 4 0))");v.parse();
        assertEquals(1,v.m_objects.size());
        v.m_message="(see 1010)";v.parse();
        assertEquals(1010,v.getTime());assertTrue(v.m_objects.isEmpty());
        v.m_message="(see broken)";assertThrows(java.io.IOException.class,v::parse);
    }
    @Test void blindedCaptainContinuesSearchingAndGrantingLeases() throws Exception {
        var out=new NeckObservationTest.Commands();double neck=0;
        try(var b=new JasonBrain(out,"Test",'r',4,"play_on",policy,false)) {
            for(int t=1010;t<=1030;t++) {
                b.senseBody("(sense_body "+t+" (head_angle "+neck+") (speed 0 0) (kick 0))");
                b.hearTeammate(t,5,"b120");
                var v=new VisualInfo("(see "+t+")");v.parse();
                int radio=out.radio.size(),looks=out.necks.size();b.processFrame(v);
                assertTrue(out.radio.size()>radio,"No visible objects must not stop captain coordination");
                assertTrue(out.radio.get(out.radio.size()-1).startsWith("\"o5_"));
                if(out.necks.size()>looks)neck+=out.necks.get(out.necks.size()-1);
            }
            assertTrue(out.actions.stream().anyMatch(a->a.startsWith("turn")),"Head sweep must eventually change body sector");
        }
    }
}
