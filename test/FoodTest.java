import java.util.*;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Before;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

// Spoilage, meat, hunting, wild game, and cleared fields
public class FoodTest
{
    private static final int WEEK = Population.BREAD_PER_WEEK;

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
                for (Resource r : Resource.values())
                    tm.getTile(x, y).extractResource(r, Integer.MAX_VALUE);
        return tm;
    }

    @Test
    public void test_spoilageRates()
    {
        // Meat spoils fastest, then bread, then wheat
        double meat = Food.SPOILAGE_PER_WEEK.get(Resource.MEAT);
        double bread = Food.SPOILAGE_PER_WEEK.get(Resource.BREAD);
        double wheat = Food.SPOILAGE_PER_WEEK.get(Resource.WHEAT);
        assertTrue(meat > bread && bread > wheat);
        // A week in an empty village: each loses its share
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        for (Resource r : Resource.values()) t.extractResource(r, Integer.MAX_VALUE);
        t.addResource(Resource.MEAT, 10000);
        t.addResource(Resource.BREAD, 10000);
        t.addResource(Resource.WHEAT, 10000);
        t.update();
        assertEquals(10000 * (1 - meat), t.getResourceQuantity(Resource.MEAT), 1.0);
        assertEquals(10000 * (1 - bread), t.getResourceQuantity(Resource.BREAD), 1.0);
        assertEquals(10000 * (1 - wheat), t.getResourceQuantity(Resource.WHEAT), 1.0);
        // Tools don't spoil
        assertTrue(Food.SPOILAGE_PER_WEEK.get(Resource.TOOLS) == null);
    }

    @Test
    public void test_provisionsCoverSpoilage()
    {
        // Packing provisions(12 weeks) lasts 12 weeks of eating and spoiling
        int per_week = 100;
        int bread = Food.provisions(Resource.BREAD, per_week, 12);
        assertTrue(bread > per_week * 12);
        double left = bread;
        for (int w = 0; w < 12; w++)
        {
            assertTrue("ran out in week " + (w + 1), left >= per_week - 1e-9);
            left = (left - per_week) * (1 - Food.SPOILAGE_PER_WEEK.get(Resource.BREAD));
        }
    }

    @Test
    public void test_meatIsEatenFirst()
    {
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        for (Resource r : Resource.values()) t.extractResource(r, Integer.MAX_VALUE);
        t.addResource(Resource.MEAT, 30);
        t.addResource(Resource.BREAD, 100);
        assertEquals(50, Food.eat(t, 50));
        assertEquals(0, t.getResourceQuantity(Resource.MEAT));
        assertEquals(80, t.getResourceQuantity(Resource.BREAD));
        // Meat counts as food: 10 people live on meat alone
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 10);
        t.getPopulation().setRandomnessOverride(true);
        t.getPolicy().getOccFrom().clear();
        t.extractResource(Resource.BREAD, Integer.MAX_VALUE);
        t.addResource(Resource.MEAT, 10 * WEEK);
        t.update();
        assertEquals(0, t.getStarvedLastTick());
    }

    @Test
    public void test_fieldsLimitFarming()
    {
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        // 10 farmers, 4 fields: 4 at full output, 6 at a quarter
        t.setFields(4);
        assertEquals(4 + 6 * Tile.UNCLEARED_YIELD, t.farmingStrength(10), 1e-9);
        // Can't clear more than the land holds
        t.setFields(1000);
        assertEquals(t.getFieldCapacity(), t.getFields(), 1e-9);
        // Forest has no room for wheat fields; farming there isn't limited
        Tile forest = new Tile(Tile.TileType.FOREST);
        assertEquals(0, forest.getFieldCapacity());
        assertEquals(10.0, forest.farmingStrength(10), 1e-9);
    }

    @Test
    public void test_toolsClearFields()
    {
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        for (Resource r : Resource.values()) t.extractResource(r, Integer.MAX_VALUE);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 10);
        t.getPopulation().setRandomnessOverride(true);
        t.getPolicy().getOccFrom().clear();
        t.addResource(Resource.BREAD, 100000);
        // No tools: all 10 clear slowly by hand
        t.update();
        assertEquals(10 * Tile.CLEAR_RATE_BY_HAND, t.getFields(), 1e-9);
        // 5 tools: 5 of the farmers clear 0.1 field each a week, the rest by hand
        t.addResource(Resource.TOOLS, 5);
        t.update();
        assertEquals(10 * Tile.CLEAR_RATE_BY_HAND + 5 * Tile.CLEAR_RATE + 5 * Tile.CLEAR_RATE_BY_HAND,
                     t.getFields(), 1e-9);
    }

    @Test
    public void test_huntingThinsTheGame()
    {
        TileManager tm = grassland(9, 9);
        Coordinate home = tm.getCoordinate(4, 4);
        Tile t = tm.getTile(home);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.HUNTER), 20);
        t.getPopulation().setRandomnessOverride(true);
        t.getPolicy().getOccFrom().clear();
        tm.addSettlement(home);
        // Week 1: game everywhere is at capacity, so each hunter catches the full rate
        tm.hunt(home);
        assertEquals(Tile.HUNT_RATE_PER_WEEK, t.getHuntYield(), 1e-9);
        assertEquals(20 * Tile.HUNT_RATE_PER_WEEK, t.getResourceQuantity(Resource.MEAT), 1.0);
        // Game only comes from the 5x5 area around home
        assertTrue(tm.getTile(4, 6).getGame() < tm.getTile(4, 6).getGameCapacity());
        assertEquals(tm.getTile(4, 7).getGameCapacity(), tm.getTile(4, 7).getGame(), 1e-9);
        // A year of 20 hunters thins the game, and each catches less
        for (int w = 0; w < Sim.WEEKS_PER_YEAR; w++) tm.update();
        assertTrue("yield " + t.getHuntYield(), t.getHuntYield() < Tile.HUNT_RATE_PER_WEEK * 0.5);
    }

    @Test
    public void test_gameRegrows()
    {
        Tile t = new Tile(Tile.TileType.FOREST);
        t.takeGame(t.getGameCapacity() * 0.5);
        double before = t.getGame();
        for (int w = 0; w < Sim.WEEKS_PER_YEAR; w++) t.update();
        assertTrue(t.getGame() > before);
        assertTrue(t.getGame() <= t.getGameCapacity());
    }

    @Test
    public void test_newVillageHuntsThenFarms()
    {
        // Settlers arrive on fresh grassland with no fields, bread for a few
        //  weeks and the tools an expedition carries
        TileManager tm = grassland(15, 15);
        Coordinate home = tm.getCoordinate(7, 7);
        Tile t = tm.getTile(home);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 14);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.GUARD), 4);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.SCOUT), 2);
        t.addResource(Resource.BREAD, 20 * WEEK * 8);
        t.addResource(Resource.TOOLS, 20);
        tm.addSettlement(home);
        boolean hunted = false;
        int starved = 0;
        for (int w = 0; w < 2 * Sim.WEEKS_PER_YEAR; w++)
        {
            tm.update();
            starved += t.getStarvedLastTick();
            if (t.getPopulation().queryNumOfOccupation(Occupation.HUNTER) > 0) hunted = true;
        }
        assertTrue("hunted while clearing fields", hunted);
        assertTrue("fields " + t.getFields(), t.getFields() >= 10);
        assertTrue(t.getPopulation().queryNumOfOccupation(Occupation.FARMER) > 0);
        assertEquals(0, starved);
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(FoodTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
