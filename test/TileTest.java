import java.util.*;
import java.lang.Math;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.After;
import org.junit.Before;
import org.junit.runner.notification.Failure;

// NOTE - One update() is one WEEK. All rate tables are annual, so the
//  expected values below are (annual rate / 52) * productionFactor(I).
//  Fractional amounts are rounded randomly (Sim.roundStochastic), so many
//  assertions allow +/- 1 from the exact expected value.
public class TileTest
{
    private Tile tile;

    // Infrastructure level the tile is upgraded to in setUp()
    private static final int INF = 1;
    // log2(1 + 1) + 1 = 2x production at infrastructure 1
    private static final double FACTOR = OccupationManager.productionFactor(INF);
    // One FARMER's weekly wheat: base rate/yr * 75% policy weight * factor
    private static final double WHEAT_PER_FARMER =
        OccupationManager.base_harvest_rates.get(Occupation.FARMER).get(Resource.WHEAT) / (double)Sim.WEEKS_PER_YEAR * 0.75 * FACTOR;
    // BREAD one creature eats in a week
    private static final int WEEK = Population.BREAD_PER_WEEK;
    // One MILLER's weekly bread: 2000/yr * factor
    private static final double BREAD_PER_MILLER = 2000.0 / Sim.WEEKS_PER_YEAR * FACTOR;
    // Upkeep is paid in labor and materials now, not copper
    private static final double UPKEEP_PER_WEEK = 0.0;

    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        // GRASSLAND so FARMERs can grow WHEAT here
        tile = new Tile(Tile.TileType.GRASSLAND);
        // Remove resources within
        for (Resource res : Resource.values())
        {
            tile.extractResource(res, 999999999);
            assertEquals(0, tile.getResourceQuantity(res));
        }
        tile.getPopulation().wipeOutPopulation();
        // Fields cleared, so farmers work at full output (see Tile FIELDS)
        tile.setFields(tile.getFieldCapacity());
        // An established village at infrastructure 1, with some copper
        tile.addResource(Resource.CP, 2900);
        tile.setInfrastructureLevel(INF);
    }

    @After
    public void tearDown()
    {
        // Remove resources within
        for (Resource res : Resource.values())
        {
            tile.extractResource(res, 999999999);
            assertEquals(0, tile.getResourceQuantity(res));
        }
        tile.getPopulation().wipeOutPopulation();
    }

    @Test
    public void test1_addPopulation()
    {
        // SETUP
        Population wp = new Population(0);
        wp.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.ARMORER), 2);
        wp.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 2);
        tile.getPopulation().absorbPopulation(wp);

        // TEST population stats
        Population out = tile.getPopulation();
        assertEquals(2, out.queryNumOfOccupation(Occupation.ARMORER));
        assertEquals(2, out.queryNumOfOccupation(Occupation.LABORER));
    }

    @Test
    public void test_toInfrastructure()
    {
        // SETUP

        // TEST
        assertEquals(INF, tile.getInfrastructureLevel());
        // Level 1 upkeep is a quarter of a worker a week, no materials, and
        //  copper isn't touched
        assertEquals(0.25, Infrastructure.upkeepLaborPerWeek(INF), 1e-9);
        assertTrue(Infrastructure.upkeepPerYear(INF).isEmpty());
        tile.update();
        assertEquals(2900 - UPKEEP_PER_WEEK, tile.getResourceQuantity(Resource.CP), 1.0);
    }

    @Test
    public void test_baseTaxation()
    {
        // SETUP
        tile.addResource(Resource.BREAD, 1000);
        Population wp = new Population(0);
        wp.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.ARMORER), 2);
        wp.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 2);
        tile.getPopulation().absorbPopulation(wp);

        // TEST
        tile.update();
        // 4 creatures eat one bread a day each, then what's left spoils a little
        double left = (1000 - 4 * WEEK) * (1.0 - Food.SPOILAGE_PER_WEEK.get(Resource.BREAD));
        assertEquals(left, tile.getResourceQuantity(Resource.BREAD), 1.0);
        // 10% of a week of income: (2 * 60 + 2 * 6) * 0.1 / 52
        double weekly_tax = (2 * 60 + 2 * 6) * 0.1 / Sim.WEEKS_PER_YEAR;
        assertEquals(2900 - UPKEEP_PER_WEEK + weekly_tax, tile.getResourceQuantity(Resource.CP), 1.5);
        assertEquals(INF, tile.getInfrastructureLevel());
    }

    @Test
    public void test_resourceHarvesting()
    {
        // SETUP - plenty of bread, and retraining turned off, so this only
        //  tests harvesting and the laborer assignment
        tile.getPolicy().getOccFrom().clear();
        tile.addResource(Resource.BREAD, 1000);
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 3);

        // TEST
        assertEquals(0, tile.getResourceQuantity(Resource.WHEAT));
        tile.update();
        assertEquals(3 * WHEAT_PER_FARMER, tile.getResourceQuantity(Resource.WHEAT), 1.0);
        // Add LABORERs to create more WHEAT
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 10);
        // Reset wheat resource to 0
        tile.extractResource(Resource.WHEAT, 999999999);
        assertEquals(0, tile.getResourceQuantity(Resource.WHEAT));
        // NOTE: Laborers won't be used due to no demand for more wheat
        tile.update();
        assertEquals(3 * WHEAT_PER_FARMER, tile.getResourceQuantity(Resource.WHEAT), 1.0);
    }

    @Test
    public void test_calculateFoodGeneration()
    {
        // SETUP
        Map<Occupation, Integer> labor_assignment = new Hashtable<Occupation, Integer>()
        {{
            put(Occupation.FARMER, 0);
            put(Occupation.MILLER, 0);
        }};
        int miller = 0; int farmer = 0;

        // TEST
        // Nobody to feed
        assertEquals(0.0, tile.calculateFoodGeneration(labor_assignment), 1e-9);
        assertEquals(0, (int)labor_assignment.get(Occupation.MILLER));
        assertEquals(0, (int)labor_assignment.get(Occupation.FARMER));

        // 10 laborers need 70 bread, which 10 laborers (each 1/5 of a worker)
        //  can't make, so they're all put to work. Farming is the bottleneck
        //  (a farmer grows far less than a miller can mill), so most farm.
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 10);
        double expected = tile.calculateFoodGeneration(labor_assignment);
        miller = labor_assignment.get(Occupation.MILLER);
        farmer = labor_assignment.get(Occupation.FARMER);
        assertEquals(10, miller + farmer);
        assertTrue("farmers " + farmer + " millers " + miller, farmer > miller);
        assertTrue(expected < 10 * WEEK);

        // Bread in stock covers the week: no laborers needed
        labor_assignment.put(Occupation.MILLER, 0);
        labor_assignment.put(Occupation.FARMER, 0);
        tile.addResource(Resource.BREAD, 10 * WEEK);
        assertEquals(10 * WEEK, tile.calculateFoodGeneration(labor_assignment), 1e-9);
        assertEquals(0, (int)labor_assignment.get(Occupation.MILLER));
        assertEquals(0, (int)labor_assignment.get(Occupation.FARMER));

        // 10 bread short, but plenty of wheat in stock: one laborer mills it
        labor_assignment.put(Occupation.MILLER, 0);
        labor_assignment.put(Occupation.FARMER, 0);
        tile.extractResource(Resource.BREAD, 10);
        tile.addResource(Resource.WHEAT, 1000);
        tile.calculateFoodGeneration(labor_assignment);
        assertEquals(1, (int)labor_assignment.get(Occupation.MILLER));
        assertEquals(0, (int)labor_assignment.get(Occupation.FARMER));

        // No laborers available
        tearDown();
        labor_assignment.put(Occupation.MILLER, 0);
        labor_assignment.put(Occupation.FARMER, 0);
        tile.calculateFoodGeneration(labor_assignment);
        assertEquals(0, (int)labor_assignment.get(Occupation.MILLER));
        assertEquals(0, (int)labor_assignment.get(Occupation.FARMER));
    }

    @Test
    public void test_harvestation_food()
    {
        // SETUP
        Map<Occupation, Integer> labor_assignment = new Hashtable<Occupation, Integer>()
        {{
            put(Occupation.FARMER, 1);
            put(Occupation.MILLER, 1);
        }};

        // TEST
        // Laborers but no Occupationals
        tile.harvest_resources(labor_assignment);
        assertEquals(0, tile.getResourceQuantity(Resource.WHEAT));
        assertEquals(0, tile.getResourceQuantity(Resource.BREAD));
        // Occupationals but no laborers. Farmers always harvest before
        //  millers process, so the miller gets this week's wheat.
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 1);
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 1);
        tile.harvest_resources(null);
        // A miller can mill more than a farmer grows, so all of the wheat
        //  becomes bread (1 WHEAT => 1 BREAD)
        assertTrue(BREAD_PER_MILLER > WHEAT_PER_FARMER);
        int wheat = tile.getResourceQuantity(Resource.WHEAT);
        int bread = tile.getResourceQuantity(Resource.BREAD);
        assertEquals(WHEAT_PER_FARMER, bread, 1.0);
        assertEquals(0, wheat, 1.0);
        // Occupational with laborers: 1.2 farmers and 1.2 millers
        tile.extractResource(Resource.WHEAT, 999999999);
        tile.extractResource(Resource.BREAD, 999999999);
        tile.harvest_resources(labor_assignment);
        bread = tile.getResourceQuantity(Resource.BREAD);
        wheat = tile.getResourceQuantity(Resource.WHEAT);
        assertEquals(1.2 * WHEAT_PER_FARMER, wheat + bread, 1.0);
        assertEquals(1.2 * WHEAT_PER_FARMER, bread, 1.0);
    }

    @Test
    public void test_harvestation_recipes()
    {
        // SETUP
        tile.addResource(Resource.CP, 2000);
        tile.addResource(Resource.FIBERS, 1000);
        tile.addResource(Resource.METAL, 1000);
        tile.addResource(Resource.CHARCOAL, 1000);

        // TEST
        // Nothing
        tile.harvest_resources(null);
        assertEquals(0, tile.getResourceQuantity(Resource.ARMOR));
        // Resource-limited armoring: 10 armorers could make ~7.7 armor this
        //  week, but 1000 CHARCOAL only covers 2.
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.ARMORER), 10);
        tile.harvest_resources(null);
        assertEquals(2, tile.getResourceQuantity(Resource.ARMOR));
        assertEquals(900, tile.getResourceQuantity(Resource.FIBERS));
        assertEquals(800, tile.getResourceQuantity(Resource.METAL));
        assertEquals(0, tile.getResourceQuantity(Resource.CHARCOAL));
        // Work-limited armoring: plenty of materials, so 10 armorers make
        //  10 * 20/yr / 52 * factor = ~7.7 armor this week
        tile.addResource(Resource.FIBERS, 100000);
        tile.addResource(Resource.METAL, 100000);
        tile.addResource(Resource.CHARCOAL, 100000);
        tile.harvest_resources(null);
        int made = tile.getResourceQuantity(Resource.ARMOR) - 2;
        assertEquals(10 * 20.0 / Sim.WEEKS_PER_YEAR * FACTOR, made, 1.0);
        assertEquals(900 + 100000 - made * 50, tile.getResourceQuantity(Resource.FIBERS));
        assertEquals(800 + 100000 - made * 100, tile.getResourceQuantity(Resource.METAL));
        assertEquals(100000 - made * 500, tile.getResourceQuantity(Resource.CHARCOAL));
    }

    @Test
    public void test_yearOfSmallProduction()
    {
        // A single armorer makes 20 * 2 = 40 armor a year at infrastructure 1,
        //  i.e. ~0.77 a week. Without random rounding this would truncate to
        //  0 every week.
        tile.addResource(Resource.FIBERS, 100000);
        tile.addResource(Resource.METAL, 100000);
        tile.addResource(Resource.CHARCOAL, 100000);
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.ARMORER), 1);
        // Ordered (nobody would buy it otherwise, see below)
        tile.addProductionOrder(Recipe.primaryFor(Resource.ARMOR), 1000);
        for (int week = 0; week < Sim.WEEKS_PER_YEAR; week++)
        {
            tile.harvest_resources(null);
        }
        int armor = tile.getResourceQuantity(Resource.ARMOR);
        assertTrue("expected ~40 armor in a year, got " + armor, armor >= 30 && armor <= 50);
    }

    @Test
    public void test_nobodyMakesWhatNobodyBuys()
    {
        // Nothing ordered and no buyers: the armorer buys materials on credit
        //  for a few weeks (Market.CREDIT_WEEKS), then stops
        tile.addResource(Resource.FIBERS, 100000);
        tile.addResource(Resource.METAL, 100000);
        tile.addResource(Resource.CHARCOAL, 100000);
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.ARMORER), 1);
        for (int week = 0; week < Sim.WEEKS_PER_YEAR; week++)
        {
            tile.harvest_resources(null);
        }
        int armor = tile.getResourceQuantity(Resource.ARMOR);
        assertTrue("expected a few armor, got " + armor, armor >= 1 && armor <= 6);
        assertTrue(tile.getMarket().debt(Occupation.ARMORER) > 0.0);
    }

    @Test
    public void test_farmersFeedTwiceTheirNumber()
    {
        // At infrastructure 0, 20 farmers grow enough wheat for about 40 people
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        for (Resource res : Resource.values()) t.extractResource(res, 999999999);
        t.setFields(20);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 20);
        int weeks = Sim.WEEKS_PER_YEAR;
        for (int i = 0; i < weeks; i++) t.harvest_resources(null);
        double people_fed = t.getResourceQuantity(Resource.WHEAT) / (double)(WEEK * weeks);
        assertEquals(40.0, people_fed, 1.0);
    }

    @Test
    public void test_starvationKillsTheUnfed()
    {
        // 10 peasants make nothing. 35 bread feeds 5 of them for the week;
        //  the other 5 go the whole week without and die.
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 10);
        tile.getPopulation().setRandomnessOverride(true);
        tile.addResource(Resource.BREAD, 5 * WEEK);
        tile.update();
        assertEquals(5, tile.getStarvedLastTick());
        assertEquals(5, tile.getPopulation().getPopulation());
        assertEquals(0, tile.getResourceQuantity(Resource.BREAD));
        // No bread at all: everyone left dies
        tile.update();
        assertEquals(5, tile.getStarvedLastTick());
        assertEquals(0, tile.getPopulation().getPopulation());
    }

    @Test
    public void test_partialRationsKeepPeopleAlive()
    {
        // 64 bread for 10 people is short of the 70 needed, but everyone
        //  gets some bread during the week, so nobody dies
        Population p = new Population();
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 10);
        assertEquals(0, p.starve(64));
        assertEquals(10, p.getPopulation());
        assertEquals(1, p.starve(63));
        assertEquals(9, p.getPopulation());
    }

    @Test
    public void test_starvationIsSpreadAcrossProfiles()
    {
        Population p = new Population();
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 60);
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 30);
        p.pushCreature(new Creature(Creature.Race.ELF, Occupation.FARMER), 10);
        // Food for 50 of 100
        assertEquals(50, p.starve(50 * WEEK));
        assertEquals(35, p.queryNumOfOccupation(Occupation.FARMER));
        assertEquals(15, p.queryNumOfOccupation(Occupation.MILLER));
    }

    @Test
    public void test_shortageRetrainsWorkersBeforeAnyoneStarves()
    {
        // 4 woodcrafters, 2 farmers, 1 laborer; one week of bread in stock.
        //  Nobody mills, so once the stock is gone they'd starve. Instead a
        //  farmer is retrained as a miller as soon as the village sees it
        //  won't make its target (what it eats + Tile.FOOD_SURPLUS): that's
        //  already in week 1, since the stock only just covers the week.
        Policy policy = tile.getPolicy();
        tile.addResource(Resource.BREAD, 7 * WEEK);
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.WOODCRAFTER), 4);
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 2);
        tile.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 1);
        tile.getPopulation().setRandomnessOverride(true);

        // Week 1: the stock covers it, and farmers start milling
        tile.update();
        assertEquals(0, tile.getStarvedLastTick());
        assertTrue(tile.getPopulation().queryNumOfOccupation(Occupation.MILLER) >= 1);
        // (the laborer may have been put to farming too)
        assertTrue(tile.getPopulation().queryNumOfOccupation(Occupation.FARMER) >= 1);
        // The new miller milled the farmer's wheat, so bread is left over
        assertTrue(tile.getResourceQuantity(Resource.BREAD) > 0);

        // Week 2: no stock to speak of, but they bake their own. Nobody starves.
        tile.update();
        assertEquals(0, tile.getStarvedLastTick());
        assertEquals(7, tile.getPopulation().getPopulation());
        // (a woodcrafter may have been put to food work too)
        assertEquals(0, policy.getDemands().size());
    }

    // Run a tile for a year from a given seed and summarise the end state
    private static String runYear(long seed)
    {
        Sim.setSeed(seed);
        Tile t = new Tile(Tile.TileType.GRASSLAND, new Coordinate(0, 0));
        t.getPopulation().absorbPopulation(new Population(400));
        t.addResource(Resource.BREAD, 5000);
        for (int week = 0; week < Sim.WEEKS_PER_YEAR; week++)
        {
            t.update();
        }
        return t.getResources().toString() + " pop=" + t.getPopulation().getPopulation();
    }

    @Test
    public void test_sameSeedSameWorld()
    {
        assertEquals(runYear(99), runYear(99));
    }

    public static void main(String[] args)
    {
        JUnitCore JUC = new JUnitCore();
        Result result = JUC.runClasses(TileTest.class);

        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
