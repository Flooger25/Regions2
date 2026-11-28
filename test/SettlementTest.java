import java.io.*;
import java.util.*;

import org.junit.Test;
import org.junit.Before;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertNotSame;

// Settlements: settled tiles that touch side to side, run as one place
//  (TileManager.regroup, Settlement)
public class SettlementTest
{
    private static final int WEEK = Population.BREAD_PER_WEEK;

    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        Sim.reset();
    }

    // Grassland with nothing on it
    private static TileManager grassland(int w, int h)
    {
        Tile.TileType[][] g = new Tile.TileType[w][h];
        for (Tile.TileType[] col : g) Arrays.fill(col, Tile.TileType.GRASSLAND);
        TileManager tm = new TileManager(g);
        for (int x = 0; x < w; x++)
            for (int y = 0; y < h; y++)
            {
                Tile t = tm.getTile(x, y);
                for (Resource r : Resource.values()) t.extractResource(r, Integer.MAX_VALUE);
                for (Resource r : Tile.REGROWTH_PER_YEAR.keySet()) t.setNatural(r, 0);
            }
        return tm;
    }

    // 'n' people of 'job' at (x, y) with 'bread' bread, settled
    private static Coordinate settle(TileManager tm, int x, int y, Occupation job, int n, int bread)
    {
        Coordinate c = tm.getCoordinate(x, y);
        Tile t = tm.getTile(c);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, job), n);
        t.addResource(Resource.BREAD, bread);
        tm.addSettlement(c);
        return c;
    }

    @Test
    public void test_touchingTilesAreOneSettlement()
    {
        TileManager tm = grassland(10, 5);
        Coordinate a = settle(tm, 2, 2, Occupation.FARMER, 10, 100);
        Coordinate b = settle(tm, 3, 2, Occupation.MILLER, 5, 50);
        Coordinate far = settle(tm, 7, 2, Occupation.FARMER, 10, 30);
        assertEquals(2, tm.getSettlementGroups().size());
        Settlement s = tm.settlementOf(a);
        assertNotNull(s);
        assertSame(s, tm.settlementOf(b));
        assertNotSame(s, tm.settlementOf(far));
        // One stockpile and one market: the bread each brought is shared
        assertEquals(150, tm.getTile(a).getResourceQuantity(Resource.BREAD));
        assertEquals(150, tm.getTile(b).getResourceQuantity(Resource.BREAD));
        assertSame(tm.getTile(a).getMarket(), tm.getTile(b).getMarket());
        assertEquals(30, tm.getTile(far).getResourceQuantity(Resource.BREAD));
        // Corners don't count as touching
        Coordinate corner = settle(tm, 4, 3, Occupation.FARMER, 5, 0);
        assertNotSame(s, tm.settlementOf(corner));
    }

    @Test
    public void test_settlementsThatGrowTogetherMerge()
    {
        TileManager tm = grassland(10, 5);
        Coordinate big = settle(tm, 2, 2, Occupation.FARMER, 30, 300);
        Coordinate small = settle(tm, 4, 2, Occupation.FARMER, 10, 100);
        String name = tm.settlementOf(big).getName();
        assertEquals(2, tm.getSettlementGroups().size());
        // The tile between them is settled: one settlement, named after the
        //  bigger, with everything both had
        Coordinate between = settle(tm, 3, 2, Occupation.LABORER, 5, 10);
        assertEquals(1, tm.getSettlementGroups().size());
        Settlement s = tm.settlementOf(small);
        assertSame(s, tm.settlementOf(big));
        assertSame(s, tm.settlementOf(between));
        assertEquals(name, s.getName());
        assertEquals(410, s.getResourceQuantity(Resource.BREAD));
        assertEquals(3, s.getTiles().size());
    }

    @Test
    public void test_aSettlementCutInTwoSplits()
    {
        TileManager tm = grassland(10, 5);
        Coordinate west = settle(tm, 2, 2, Occupation.FARMER, 20, 0);
        Coordinate middle = settle(tm, 3, 2, Occupation.FARMER, 1, 0);
        Coordinate east = settle(tm, 4, 2, Occupation.FARMER, 20, 0);
        Settlement s = tm.settlementOf(west);
        s.addResource(Resource.STONE, 1000);
        assertEquals(1, tm.getSettlementGroups().size());
        // The middle empties: two settlements, the stores shared out by people
        tm.getTile(middle).getPopulation().wipeOutPopulation();
        tm.getSettlements().remove(middle);
        tm.regroup();
        assertEquals(2, tm.getSettlementGroups().size());
        assertNotSame(tm.settlementOf(west), tm.settlementOf(east));
        assertEquals(null, tm.settlementOf(middle));
        int w = tm.getTile(west).getResourceQuantity(Resource.STONE);
        int e = tm.getTile(east).getResourceQuantity(Resource.STONE);
        assertEquals(1000, w + e);
        assertEquals(500, w, 30);
        assertNotSame(tm.getTile(west).getResources(), tm.getTile(east).getResources());
    }

    @Test
    public void test_farmTilesFeedTheTown()
    {
        // A farm tile next to a town tile of priests, who grow nothing. The
        //  settlement makes plenty, so nobody starves and the priests stay
        //  priests.
        TileManager tm = grassland(10, 5);
        Coordinate farm = tm.getCoordinate(2, 2);
        Tile ft = tm.getTile(farm);
        ft.setInfrastructureLevel(1);
        ft.setFields(40);
        ft.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 40);
        ft.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 16);
        tm.addSettlement(farm);
        Coordinate town = settle(tm, 3, 2, Occupation.PRIEST, 30, 0);
        tm.getTile(town).setInfrastructureLevel(1);
        tm.settlementOf(farm).addResource(Resource.BREAD, 86 * WEEK * 4);
        int starved = 0;
        for (int w = 0; w < Sim.WEEKS_PER_YEAR; w++)
        {
            tm.update();
            starved += tm.getTile(farm).getStarvedLastTick() + tm.getTile(town).getStarvedLastTick();
        }
        assertEquals(0, starved);
        assertTrue("priests: " + tm.getTile(town).getPopulation().queryNumOfOccupation(Occupation.PRIEST),
                   tm.getTile(town).getPopulation().queryNumOfOccupation(Occupation.PRIEST) >= 25);
        assertEquals(0, tm.getTile(town).getPopulation().queryNumOfOccupation(Occupation.FARMER));
    }

    @Test
    public void test_settlementsSurviveSavingAndLoading() throws Exception
    {
        TileManager tm = grassland(10, 5);
        Coordinate a = settle(tm, 2, 2, Occupation.FARMER, 10, 100);
        Coordinate b = settle(tm, 3, 2, Occupation.MILLER, 5, 50);
        String name = tm.settlementOf(a).getName();
        File f = File.createTempFile("settlement", ".pulchra");
        f.deleteOnExit();
        SaveGame.save(tm, "none", 10, 5, f);
        TileManager back = SaveGame.restore(SaveGame.read(f));
        Settlement s = back.settlementOf(back.getCoordinate(2, 2));
        assertNotNull(s);
        assertEquals(name, s.getName());
        assertSame(s, back.settlementOf(back.getCoordinate(3, 2)));
        // Still one shared stockpile
        assertSame(back.getTile(2, 2).getResources(), back.getTile(3, 2).getResources());
        assertEquals(150, back.getTile(3, 2).getResourceQuantity(Resource.BREAD));
    }
}
