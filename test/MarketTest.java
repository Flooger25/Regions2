import java.util.*;

import org.junit.Test;
import org.junit.Before;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

// A Tile's market (Market): who owns what, prices, and eating
public class MarketTest
{
    private static final int WEEK = Population.BREAD_PER_WEEK;

    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
    }

    // An empty grassland tile with 'farmers' FARMERs and 'millers' MILLERs
    private Tile village(int farmers, int millers)
    {
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        for (Resource r : Resource.values()) t.extractResource(r, Integer.MAX_VALUE);
        t.setFields(farmers);
        if (farmers > 0) t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), farmers);
        if (millers > 0) t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), millers);
        return t;
    }

    @Test
    public void test_farmersSellWheatToMillers()
    {
        // Farmers own their wheat and millers their bread; millers buy the
        //  wheat (on credit at first), so the farmers end up with bread
        Tile t = village(20, 3);
        for (int i = 0; i < 10; i++) t.harvest_resources(null);
        Market m = t.getMarket();
        assertTrue("farmers earn bread", m.held(Occupation.FARMER, Resource.BREAD) > 0.0);
        assertTrue("millers baked bread", t.getResourceQuantity(Resource.BREAD) > 0);
        assertTrue(m.getSold().getOrDefault(Resource.WHEAT, 0.0) > 0.0);
        // Whatever the groups own is there
        for (Resource r : Resource.values())
        {
            assertTrue(r + " owned beyond what's there", m.totalHeld(r) <= t.getResourceQuantity(r) + 1e-6);
        }
    }

    @Test
    public void test_scarceGoodsGetDearer()
    {
        // The village wants stone for upkeep and nobody has any: the price
        //  climbs. Then a big pile arrives and it falls.
        Tile t = village(10, 2);
        t.setInfrastructureLevel(3);
        t.addResource(Resource.BREAD, 5000);
        Market m = t.getMarket();
        for (int i = 0; i < 10; i++) t.harvest_resources(null);
        double scarce = m.price(Resource.STONE);
        assertTrue("stone dearer: " + scarce, scarce > Market.reference(Resource.STONE));
        t.addResource(Resource.STONE, 1000000);
        for (int i = 0; i < 20; i++) t.harvest_resources(null);
        assertTrue("stone cheaper: " + m.price(Resource.STONE), m.price(Resource.STONE) < scarce);
    }

    @Test
    public void test_theHungryAreHelpedBeforeAnyoneStarves()
    {
        // Peasants make nothing and own nothing; the farmers own all the
        //  bread. Nobody starves while there's food in the Tile, and the
        //  peasants' help is recorded.
        Tile t = village(5, 0);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 5);
        Market m = t.getMarket();
        t.addProduced(Occupation.FARMER, Resource.BREAD, 10 * WEEK * 3);
        int eaten = m.feed(t, 10 * WEEK);
        assertEquals(10 * WEEK, eaten);
        m.endWeek(t.getPopulation());
        assertTrue(m.getRelief(Occupation.PEASANT) > 0.0);
        assertEquals(0.0, m.getRelief(Occupation.FARMER), 1e-9);
    }

    @Test
    public void test_aVillageStillFeedsItself()
    {
        // A year of a small farming village: with the market in between
        //  harvest and milling, nobody starves
        Tile t = village(30, 4);
        t.addResource(Resource.BREAD, 30 * WEEK * 4);
        int starved = 0;
        for (int i = 0; i < Sim.WEEKS_PER_YEAR; i++)
        {
            t.update();
            starved += t.getStarvedLastTick();
        }
        assertEquals(0, starved);
        assertTrue(t.getMarket().getIncome(Occupation.FARMER) > 0.0);
    }
}
