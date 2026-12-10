import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
class ContestedBallTest {
    @Test void oldContestDoesNotTriggerAnUnrelatedEscape() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",
                Path.of(System.getProperty("robocup.root"),"agents/player.asl"),false)) {
            for(int t:new int[]{1,4,7,25}) {
                var v=new VisualInfo("(see "+t+" ((g r) 72.5 0) ((f c) 20 0) ((b) 0.5 0) ((p \"Other\" 5) 0.7 180))");
                v.parse();b.processFrame(v);
            }
            var kicks=out.actions.stream().filter(a->a.startsWith("kick")).toList();
            assertEquals(4,kicks.size());
            assertTrue(Double.parseDouble(kicks.get(3).split(" ")[1])<30);
        }
    }
    @Test void repeatedContestedTouchesChangeDirectionAndIncreasePace() throws Exception {
        var out=new ReactionTest.Commands();
        try(var b=new JasonBrain(out,"Test",'l',4,"play_on",
                Path.of(System.getProperty("robocup.root"),"agents/player.asl"),false)) {
            for(int t:new int[]{1,4,7,10}) {
                var v=new VisualInfo("(see "+t+" ((g r) 72.5 0) ((f c) 20 0) ((b) 0.5 0) ((p \"Other\" 5) 0.7 180))");
                v.parse();b.processFrame(v);
            }
            var kicks=out.actions.stream().filter(a->a.startsWith("kick")).toList();
            assertEquals(4,kicks.size(),out.actions.toString());
            double initial=Double.parseDouble(kicks.get(0).split(" ")[1]);
            String[] escaped=kicks.get(3).split(" ");
            assertTrue(Double.parseDouble(escaped[1])>initial*2,kicks.toString());
            assertTrue(Math.abs(Double.parseDouble(escaped[2]))>=80,kicks.toString());
        }
    }
}
