import java.io.*;
import java.util.*;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotSame;
import org.junit.Before;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

// Saving and loading a world
public class SaveGameTest
{
    private static final String MAP = "bin/maps/ismaia_base_50x25.png";

    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        Sim.reset();
    }

    // Everything worth comparing about a world, as text
    private static String snapshot(TileManager tm)
    {
        StringBuilder sb = new StringBuilder(Sim.getDateString()).append('\n');
        for (Coordinate c : tm.getSettlements())
        {
            Tile t = tm.getTile(c);
            sb.append(c).append(' ').append(t.getPopulation().getPopulation()).append(' ')
              .append(t.getInfrastructureLevel()).append(' ').append(t.getResources()).append('\n');
        }
        sb.append(tm.getProjects().size()).append(" projects, ").append(tm.getExpeditions().size())
          .append(" expeditions, ").append(tm.getEventLog().size()).append(" events\n");
        List<String> log = tm.getEventLog();
        if (!log.isEmpty()) sb.append(log.get(log.size() - 1));
        return sb.toString();
    }

    private static void run(TileManager tm, int weeks)
    {
        PrintStream real = System.out;
        System.setOut(new PrintStream(new OutputStream() { public void write(int b) {} }));
        try
        {
            for (int w = 0; w < weeks; w++) tm.update();
        }
        finally
        {
            System.setOut(real);
        }
    }

    @Test
    public void test_loadingContinuesTheSameRun() throws Exception
    {
        TileManager tm = new TileManager(50, 25, MAP);
        // Something going on: an expedition being prepared
        tm.orderExpedition(tm.getStartingSettlements().get(0), 2, 4, 14, 12, true);
        run(tm, 3 * Sim.WEEKS_PER_YEAR);
        File file = File.createTempFile("pulchra", SaveGame.EXTENSION);
        file.deleteOnExit();
        SaveGame.save(tm, MAP, 50, 25, file);
        String at_save = snapshot(tm);

        // Carry on without stopping
        run(tm, 2 * Sim.WEEKS_PER_YEAR);
        String carried_on = snapshot(tm);

        // Load the save and run the same two years
        SaveGame.Data d = SaveGame.read(file);
        assertEquals(50, d.width);
        assertEquals(MAP, d.map_path);
        TileManager loaded = SaveGame.restore(d);
        assertNotSame(tm, loaded);
        assertEquals("the save holds the world as it was", at_save, snapshot(loaded));
        run(loaded, 2 * Sim.WEEKS_PER_YEAR);
        assertEquals("and runs on exactly as if it never stopped", carried_on, snapshot(loaded));
    }

    @Test
    public void test_notASave() throws Exception
    {
        File file = File.createTempFile("pulchra", SaveGame.EXTENSION);
        file.deleteOnExit();
        try (FileOutputStream out = new FileOutputStream(file)) { out.write("hello".getBytes()); }
        boolean failed = false;
        try
        {
            SaveGame.read(file);
        }
        catch (Exception e)
        {
            failed = true;
        }
        assertTrue(failed);
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(SaveGameTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
