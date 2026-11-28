import java.util.*;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import org.junit.Before;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

// Occupation conversions, recipes, and which terrain things can be
// harvested on. Expected values come from Statistics.xlsx.
public class ProductionTest
{
    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
    }

    // A tile of 'type' at infrastructure 0 with nothing on it
    private static Tile emptyTile(Tile.TileType type)
    {
        Tile t = new Tile(type);
        for (Resource r : Resource.values())
        {
            t.extractResource(r, Integer.MAX_VALUE);
        }
        t.getPopulation().wipeOutPopulation();
        return t;
    }

    // ---------------------------------------------------------------
    // Occupation conversions
    // ---------------------------------------------------------------

    @Test
    public void test_conversionsMatchSheet()
    {
        // isValidConversion(dest, src)
        assertTrue(OccupationManager.isValidConversion(Occupation.LABORER, Occupation.PEASANT));
        assertTrue(OccupationManager.isValidConversion(Occupation.FARMER, Occupation.LABORER));
        assertTrue(OccupationManager.isValidConversion(Occupation.MASON, Occupation.MINER));
        assertTrue(OccupationManager.isValidConversion(Occupation.CHARCOALER, Occupation.LUMBERJACK));
        assertTrue(OccupationManager.isValidConversion(Occupation.ARMORER, Occupation.WEAPONCRAFTER));
        assertTrue(OccupationManager.isValidConversion(Occupation.PRIEST, Occupation.CLERIC));
        assertTrue(OccupationManager.isValidConversion(Occupation.POLITICIAN, Occupation.NOBLE));
        // Red cells in the sheet
        assertFalse(OccupationManager.isValidConversion(Occupation.PEASANT, Occupation.ARMORER));
        assertFalse(OccupationManager.isValidConversion(Occupation.NOBLE, Occupation.PEASANT));
        assertFalse(OccupationManager.isValidConversion(Occupation.ARMORER, Occupation.CHARCOALER));
        // Nobody converts into themselves
        for (Occupation o : Occupation.values())
        {
            assertFalse(o.name(), OccupationManager.isValidConversion(o, o));
        }
    }

    @Test
    public void test_everyOccupationCanBeReached()
    {
        // Every Occupation in the sheet can be trained into from at least one other
        for (Occupation o : Occupation.values())
        {
            if (o == Occupation.ADVENTURER) continue; // not in the sheet
            Map<Occupation, Integer> sources = OccupationManager.occupation_conversion_policy.get(o);
            assertTrue(o.name() + " can't be reached", sources != null && !sources.isEmpty());
        }
    }

    @Test
    public void test_conversionTablesAgree()
    {
        // The destination => source table is built from the can_become rows
        int pairs = 0;
        for (Map.Entry<Occupation, List<Occupation>> row : OccupationManager.can_become.entrySet())
        {
            for (Occupation dest : row.getValue())
            {
                assertTrue(OccupationManager.isValidConversion(dest, row.getKey()));
                pairs++;
            }
        }
        int total = 0;
        for (Map<Occupation, Integer> sources : OccupationManager.occupation_conversion_policy.values())
        {
            total += sources.size();
        }
        assertEquals(pairs, total);
    }

    // ---------------------------------------------------------------
    // Recipes
    // ---------------------------------------------------------------

    @Test
    public void test_everyRecipeHasACrafter()
    {
        // Each recipe must be made by some Occupation, otherwise it can never
        //  be produced (as BRICK couldn't before)
        for (Resource product : Tile.recipes.keySet())
        {
            boolean crafted = false;
            for (Map<Resource, Boolean> makes : OccupationManager.process_policy.values())
            {
                if (makes.get(product) != null) crafted = true;
            }
            assertTrue(product.name() + " has no crafter", crafted);
            assertTrue(product.name() + " has no rate", OccupationManager.recipe_rates.get(product) != null);
        }
        // ...and every crafter makes something that has a recipe
        for (Map.Entry<Occupation, Map<Resource, Boolean>> entry : OccupationManager.process_policy.entrySet())
        {
            for (Resource r : entry.getValue().keySet())
            {
                assertTrue(entry.getKey() + " makes " + r + " which has no recipe", Tile.recipes.get(r) != null);
            }
        }
    }

    @Test
    public void test_harvestedResourcesArePrimary()
    {
        // Harvesters only gather raw resources; crafted ones come from recipes
        for (Map<Resource, Integer> rates : OccupationManager.base_harvest_rates.values())
        {
            for (Resource r : rates.keySet())
            {
                assertTrue(r + " is harvested but also has a recipe", Tile.recipes.get(r) == null);
            }
        }
    }

    @Test
    public void test_masonsMakeBricks()
    {
        Tile t = emptyTile(Tile.TileType.HILLS);
        t.addResource(Resource.STONE, 1000);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MASON), 1);
        t.harvest_resources(null);
        // 1000 bricks/yr at infrastructure 0 => ~19 a week, 1 STONE per 2 BRICK
        int bricks = t.getResourceQuantity(Resource.BRICK);
        assertTrue("bricks made: " + bricks, bricks >= 18 && bricks <= 20);
        assertEquals(1000 - bricks / 2, t.getResourceQuantity(Resource.STONE));
    }

    @Test
    public void test_lumberComesFromWoodcrafters()
    {
        // A lumberjack alone makes LOGS but no LUMBER
        Tile t = emptyTile(Tile.TileType.FOREST);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK), 10);
        t.harvest_resources(null);
        assertTrue(t.getResourceQuantity(Resource.LOGS) > 0);
        assertEquals(0, t.getResourceQuantity(Resource.LUMBER));
        // Add a woodcrafter and the logs become lumber
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.WOODCRAFTER), 1);
        t.harvest_resources(null);
        assertTrue(t.getResourceQuantity(Resource.LUMBER) > 0);
    }

    // ---------------------------------------------------------------
    // Terrain
    // ---------------------------------------------------------------

    @Test
    public void test_occupationTerrain()
    {
        // Miners work hills and mountains only
        Tile forest = emptyTile(Tile.TileType.FOREST);
        forest.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MINER), 10);
        forest.harvest_resources(null);
        assertEquals(0, forest.getResourceQuantity(Resource.STONE));

        Tile hills = emptyTile(Tile.TileType.HILLS);
        hills.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MINER), 10);
        hills.harvest_resources(null);
        assertTrue(hills.getResourceQuantity(Resource.STONE) > 0);
        assertTrue(hills.getResourceQuantity(Resource.METAL) > 0);

        // Lumberjacks can't work grassland
        Tile grass = emptyTile(Tile.TileType.GRASSLAND);
        grass.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK), 10);
        grass.harvest_resources(null);
        assertEquals(0, grass.getResourceQuantity(Resource.LOGS));
    }

    @Test
    public void test_onlyLocalResourcesAreHarvested()
    {
        // A farmer in a forest grows no wheat, and spends all of their time on fibers
        Tile forest = emptyTile(Tile.TileType.FOREST);
        forest.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 10);
        forest.harvest_resources(null);
        assertEquals(0, forest.getResourceQuantity(Resource.WHEAT));
        // 10 farmers * 5000 fibers/yr / 52
        assertEquals(10 * 5000.0 / Sim.WEEKS_PER_YEAR, forest.getResourceQuantity(Resource.FIBERS), 1.0);
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(ProductionTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
