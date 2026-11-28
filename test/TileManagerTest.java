import java.util.*;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

// NOTE - Map paths are relative to the Regions2 folder; run via run.bat.
public class TileManagerTest
{
    private static void checkSettlement(TileManager tm, Coordinate c)
    {
        Tile t = tm.getTile(c);
        assertEquals(Tile.TileType.GRASSLAND, t.getTileType());
        // 110 adults and their children
        assertEquals(110, t.getPopulation().getAdultCount());
        assertEquals((int)Math.round(110 * TileManager.STARTING_CHILDREN_PER_ADULT), t.getPopulation().getChildCount());
    }

    @Test
    public void test_startingSettlementsAreSpacedOut()
    {
        // Several seeds, so it isn't one lucky placement
        for (long seed = 1; seed <= 10; seed++)
        {
            Sim.setSeed(seed);
            TileManager tm = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png");
            ArrayList<Coordinate> s = tm.getStartingSettlements();
            assertEquals(2, s.size());
            double d = s.get(0).distance(s.get(1));
            assertTrue("seed " + seed + ": " + d + " tiles apart",
                Math.abs(d - TileManager.starting_settlement_spacing) <= TileManager.starting_settlement_slack);
            checkSettlement(tm, s.get(0));
            checkSettlement(tm, s.get(1));
        }
    }

    @Test
    public void test_smallMapStillGetsTwoSettlements()
    {
        // The 5x5 map is too small for 20 tiles, so they go as far apart as it allows
        Sim.setSeed(Sim.DEFAULT_SEED);
        TileManager tm = new TileManager(5, 5, "bin/maps/ismaia_base_5x5.png");
        ArrayList<Coordinate> s = tm.getStartingSettlements();
        assertEquals(2, s.size());
        assertTrue(s.get(0) != s.get(1));
        checkSettlement(tm, s.get(0));
        checkSettlement(tm, s.get(1));
    }

    @Test
    public void test_sameSeedSamePlaces()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        String a = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png").getStartingSettlements().toString();
        Sim.setSeed(Sim.DEFAULT_SEED);
        String b = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png").getStartingSettlements().toString();
        assertEquals(a, b);
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(TileManagerTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
