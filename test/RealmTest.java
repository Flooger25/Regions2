import java.io.*;
import java.util.*;

import org.junit.Test;
import org.junit.Before;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertNotSame;

// States: political entities that rule settlements (TileManager.assignStates)
public class RealmTest
{
    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        Sim.reset();
    }

    private static TileManager grassland(int w, int h)
    {
        Tile.TileType[][] g = new Tile.TileType[w][h];
        for (Tile.TileType[] col : g) Arrays.fill(col, Tile.TileType.GRASSLAND);
        TileManager tm = new TileManager(g);
        for (int x = 0; x < w; x++)
            for (int y = 0; y < h; y++)
                for (Resource r : Resource.values()) tm.getTile(x, y).extractResource(r, Integer.MAX_VALUE);
        return tm;
    }

    private static Coordinate settle(TileManager tm, int x, int y, int people)
    {
        Coordinate c = tm.getCoordinate(x, y);
        tm.getTile(c).getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), people);
        tm.addSettlement(c);
        return c;
    }

    @Test
    public void test_startingSettlementsFoundKingdoms()
    {
        TileManager tm = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png");
        assertEquals(2, tm.getRealms().size());
        for (Coordinate home : tm.getStartingSettlements())
        {
            Settlement g = tm.settlementOf(home);
            State st = g.getState();
            assertNotNull(st);
            assertSame(g, st.getCapital());
            assertEquals("Kingdom of " + g.getName(), st.getName());
            assertSame(st, tm.getState(home));
        }
        assertNotSame(tm.getState(tm.getStartingSettlements().get(0)), tm.getState(tm.getStartingSettlements().get(1)));
        // Land nobody has settled isn't ruled by anyone
        assertNull(tm.getState(tm.getCoordinate(25, 12)));
    }

    @Test
    public void test_expeditionSettlementJoinsItsFoundersState()
    {
        TileManager tm = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png");
        Coordinate home = tm.getStartingSettlements().get(0);
        State st = tm.getState(home);
        Project p = tm.orderExpedition(home, 2, 4, 14, 12, true);
        for (int i = 0; i < 40 && p.getExpedition() == null; i++) tm.update();
        Expedition e = p.getExpedition();
        assertNotNull(e);
        for (int i = 0; i < 60 && e.isActive(); i++) tm.update();
        assertEquals(Expedition.Status.SETTLED, e.getStatus());
        Settlement founded = tm.settlementOf(e.getFounded());
        assertNotNull(founded);
        assertNotSame(tm.settlementOf(home), founded);
        assertSame(st, founded.getState());
        assertTrue(st.getMembers().contains(founded));
        assertEquals(2, st.getMembers().size());
    }

    @Test
    public void test_mergingSettlementsKeepTheBiggerOnesState()
    {
        TileManager tm = grassland(10, 5);
        Coordinate big = settle(tm, 2, 2, 30);
        Coordinate small = settle(tm, 4, 2, 10);
        State a = tm.foundState(tm.settlementOf(big));
        State b = tm.foundState(tm.settlementOf(small));
        assertEquals(2, tm.getRealms().size());
        // Growing together: one settlement, in the bigger one's state; the
        //  other state has nothing left and falls
        settle(tm, 3, 2, 5);
        assertSame(a, tm.getState(small));
        assertSame(a, tm.getState(big));
        assertEquals(1, tm.getRealms().size());
        assertTrue(!tm.getRealms().contains(b));
    }

    @Test
    public void test_aStateRulesTheLandAroundItsSettlements()
    {
        // The 5x5 square around each settled tile
        TileManager tm = grassland(12, 9);
        Coordinate home = settle(tm, 3, 4, 20);
        State st = tm.foundState(tm.settlementOf(home));
        tm.regroup();
        assertSame(st, tm.getState(tm.getCoordinate(5, 6)));
        assertSame(st, tm.getState(tm.getCoordinate(1, 2)));
        assertNull(tm.getState(tm.getCoordinate(6, 4)));
        assertEquals(25, tm.territorySize(st));
    }

    @Test
    public void test_whereStatesMeetTheBorderRunsHalfway()
    {
        TileManager tm = grassland(12, 9);
        Coordinate a_home = settle(tm, 2, 4, 20);
        Coordinate b_home = settle(tm, 6, 4, 20);
        State a = tm.foundState(tm.settlementOf(a_home));
        State b = tm.foundState(tm.settlementOf(b_home));
        tm.regroup();
        // Nearer one side or the other
        assertSame(a, tm.getState(tm.getCoordinate(3, 4)));
        assertSame(b, tm.getState(tm.getCoordinate(5, 4)));
        // Exactly halfway: nobody's
        assertNull(tm.getState(tm.getCoordinate(4, 4)));
        assertNull(tm.getState(tm.getCoordinate(4, 2)));
        // Same number of square steps, but straight-line closer to b
        Coordinate b2 = settle(tm, 6, 5, 5);
        assertSame(b, tm.getState(b2));
        assertSame(b, tm.getState(tm.getCoordinate(4, 6)));
    }

    @Test
    public void test_newTilesOfASettlementAreItsStates()
    {
        // People moving out over the cap settle next door: same settlement,
        //  same state
        TileManager tm = grassland(5, 5);
        Coordinate home = settle(tm, 2, 2, 80);
        State st = tm.foundState(tm.settlementOf(home));
        tm.getTile(home).addResource(Resource.BREAD, 8000);
        tm.overflow(home);
        int ruled = 0;
        for (Coordinate c : tm.getSettlements()) if (tm.getState(c) == st) ruled++;
        assertEquals(2, ruled);
    }

    @Test
    public void test_statesSurviveSavingAndLoading() throws Exception
    {
        TileManager tm = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png");
        Coordinate home = tm.getStartingSettlements().get(0);
        String name = tm.getState(home).getName();
        File f = File.createTempFile("realm", ".pulchra");
        f.deleteOnExit();
        SaveGame.save(tm, "bin/maps/ismaia_base_50x25.png", 50, 25, f);
        TileManager back = SaveGame.restore(SaveGame.read(f));
        assertEquals(2, back.getRealms().size());
        State st = back.getState(back.getCoordinate(home.x, home.y));
        assertNotNull(st);
        assertEquals(name, st.getName());
        assertSame(back.settlementOf(back.getCoordinate(home.x, home.y)), st.getCapital());
    }
}
