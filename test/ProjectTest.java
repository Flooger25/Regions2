import java.util.*;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import org.junit.Before;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

// Recipes, training, gathering, and projects preparing expeditions
public class ProjectTest
{
    private static final Tile.TileType G = Tile.TileType.GRASSLAND;
    private static final int WEEK = Population.BREAD_PER_WEEK;

    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        Sim.reset();
    }

    // A grassland map with nothing lying on any tile
    private static TileManager emptyGrassland(int w, int h)
    {
        Tile.TileType[][] g = new Tile.TileType[w][h];
        for (Tile.TileType[] col : g) Arrays.fill(col, G);
        TileManager tm = new TileManager(g);
        for (int x = 0; x < w; x++)
            for (int y = 0; y < h; y++)
                for (Resource r : Resource.values())
                    tm.getTile(x, y).extractResource(r, Integer.MAX_VALUE);
        return tm;
    }

    // A starting-style village: 40 farmers, 12 millers, 58 laborers, 4 weeks of bread
    private static Coordinate village(TileManager tm, int x, int y)
    {
        Coordinate c = tm.getCoordinate(x, y);
        Tile t = tm.getTile(c);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 40);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 12);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 58);
        t.addResource(Resource.BREAD, 110 * WEEK * 4);
        t.addResource(Resource.CP, 1000);
        t.addResource(Resource.LUMBER, 100);
        t.setFields(TileManager.STARTING_FIELDS);
        t.setInfrastructureLevel(1);
        tm.addSettlement(c);
        return c;
    }

    // Scatter some logs and stone around (x, y) for laborers to gather
    private static void scatterMaterials(TileManager tm, int x, int y)
    {
        for (int dx = -2; dx <= 2; dx++)
            for (int dy = -2; dy <= 2; dy++)
            {
                if (dx == 0 && dy == 0) continue;
                tm.getTile(x + dx, y + dy).addResource(Resource.LOGS, 3);
                tm.getTile(x + dx, y + dy).addResource(Resource.STONE, 5);
            }
    }

    // ---------------------------------------------------------------
    // Recipes and training paths
    // ---------------------------------------------------------------

    @Test
    public void test_recipesAndAlternatives()
    {
        assertEquals(2, Recipe.forProduct(Resource.TOOLS).size());
        assertEquals(2, Recipe.forProduct(Resource.WEAPONS).size());
        assertEquals(15, Recipe.primaryFor(Resource.LUMBER).batchSize());
        assertEquals(1, Recipe.primaryFor(Resource.BREAD).batchSize());
        // The older tables are built from the recipe list
        assertEquals(Recipe.primaryFor(Resource.BREAD).inputs, Tile.recipes.get(Resource.BREAD));
        assertEquals(2000, (int)OccupationManager.recipe_rates.get(Resource.BREAD));
        assertTrue(OccupationManager.process_policy.get(Occupation.WOODCRAFTER).containsKey(Resource.TOOLS));
        // Each maker has at most one default recipe
        for (Occupation o : Occupation.values())
        {
            int defaults = 0;
            for (Recipe r : Recipe.byMaker(o)) if (r.is_default) defaults++;
            assertTrue(o.name(), defaults <= 1);
        }
    }

    @Test
    public void test_trainingPaths()
    {
        assertEquals(Arrays.asList(Occupation.HIRELING, Occupation.GUARD),
                     Training.path(Occupation.LABORER, Occupation.GUARD));
        assertEquals(Arrays.asList(Occupation.HIRELING, Occupation.SCOUT),
                     Training.path(Occupation.LABORER, Occupation.SCOUT));
        // The first woodcrafter mustn't need tools (which only woodcrafters make)
        List<Occupation> wood = Training.path(Occupation.LABORER, Occupation.WOODCRAFTER);
        assertEquals(Occupation.WOODCRAFTER, wood.get(wood.size() - 1));
        for (Occupation step : wood)
        {
            assertTrue(step + " needs materials", Training.costOf(step).materials.isEmpty());
        }
        assertTrue(Training.path(Occupation.SCOUT, Occupation.SCOUT).isEmpty());
        assertEquals(4, Training.weeks(Training.path(Occupation.LABORER, Occupation.GUARD)));
    }

    // ---------------------------------------------------------------
    // Training
    // ---------------------------------------------------------------

    @Test
    public void test_traineesDontWorkButEat()
    {
        TileManager tm = emptyGrassland(5, 5);
        Tile t = tm.getTile(2, 2);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 10);
        t.getPopulation().setRandomnessOverride(true);
        t.addResource(Resource.BREAD, 1000);
        // All 10 farmers go to train as millers (1 week)
        assertEquals(10, t.startTraining("test", Occupation.FARMER,
            Training.path(Occupation.FARMER, Occupation.MILLER), 10));
        assertEquals(0, t.getAvailable(Occupation.FARMER));
        t.update();
        // Nobody farmed this week, but everyone ate
        assertEquals(0, t.getResourceQuantity(Resource.WHEAT));
        double left = (1000 - 10 * WEEK) * (1.0 - Food.SPOILAGE_PER_WEEK.get(Resource.BREAD));
        assertEquals(left, t.getResourceQuantity(Resource.BREAD), 1.0);
        // ...and they're millers now
        assertEquals(10, t.getPopulation().queryNumOfOccupation(Occupation.MILLER));
        assertTrue(t.getTraining().isEmpty());
    }

    @Test
    public void test_trainingWaitsForMaterialsAndUsesThem()
    {
        TileManager tm = emptyGrassland(5, 5);
        Tile t = tm.getTile(2, 2);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.HIRELING), 2);
        t.getPopulation().setRandomnessOverride(true);
        t.addResource(Resource.BREAD, 1000);
        t.startTraining("test", Occupation.HIRELING, Arrays.asList(Occupation.GUARD), 2);
        // No weapons: the guard course can't start
        t.update();
        t.update();
        assertEquals(0, t.getPopulation().queryNumOfOccupation(Occupation.GUARD));
        assertEquals(Integer.valueOf(2), t.getTrainingMaterialsNeeded().get(Resource.WEAPONS));
        // Weapons arrive: 3 weeks later they're guards, and the weapons are used up
        t.addResource(Resource.WEAPONS, 2);
        for (int i = 0; i < Training.costOf(Occupation.GUARD).weeks; i++) t.update();
        assertEquals(2, t.getPopulation().queryNumOfOccupation(Occupation.GUARD));
        assertEquals(0, t.getResourceQuantity(Resource.WEAPONS));
    }

    // ---------------------------------------------------------------
    // Gathering
    // ---------------------------------------------------------------

    @Test
    public void test_gatheringIsLimitedAndLocal()
    {
        TileManager tm = emptyGrassland(15, 15);
        Coordinate home = tm.getCoordinate(7, 7);
        Tile t = tm.getTile(home);
        // 3 laborers, plenty of food so none are needed for farming
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 3);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.WOODCRAFTER), 1);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.SCOUT), 1);
        t.getPopulation().setRandomnessOverride(true);
        t.addResource(Resource.BREAD, 10000);
        t.addResource(Resource.STONE, 100);
        tm.addSettlement(home);
        tm.getTile(8, 7).addResource(Resource.LOGS, 100);   // in reach
        tm.getTile(11, 7).addResource(Resource.LOGS, 100);  // too far
        // Another settlement inside the area: its land isn't ours to take.
        //  (It needs people, or it would be removed as died out. Two tiles
        //  away: right next door it would be part of ours.)
        tm.getTile(5, 7).addResource(Resource.LOGS, 100);
        tm.getTile(5, 7).getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 2);
        tm.getTile(5, 7).getPopulation().setRandomnessOverride(true);
        tm.getTile(5, 7).addResource(Resource.BREAD, 1000);
        tm.addSettlement(tm.getCoordinate(5, 7));
        // Lots of tools needed => lots of lumber => logs
        tm.orderExpedition(home, 1, 0, 0, 1, false).getKit().put(Resource.TOOLS, 500);
        tm.update();
        int took = 100 - tm.getTile(8, 7).getResourceQuantity(Resource.LOGS);
        assertTrue("took " + took, took > 0 && took <= 3 * Project.GATHER_PER_LABORER_PER_WEEK);
        assertEquals(100, tm.getTile(11, 7).getResourceQuantity(Resource.LOGS));
        assertEquals(100, tm.getTile(5, 7).getResourceQuantity(Resource.LOGS));
    }

    // ---------------------------------------------------------------
    // Projects
    // ---------------------------------------------------------------

    @Test
    public void test_villagePreparesAndLaunchesAnExpedition()
    {
        TileManager tm = emptyGrassland(31, 31);
        Coordinate home = village(tm, 15, 15);
        scatterMaterials(tm, 15, 15);
        Project p = tm.orderExpedition(home, 2, 4, 14, 12, true);
        assertNotNull(p);
        int starved = 0;
        for (int week = 0; week < 30 && p.getExpedition() == null; week++)
        {
            tm.update();
            starved += tm.getTile(home).getStarvedLastTick();
        }
        assertEquals("nobody at home starved", 0, starved);
        assertEquals(Project.Status.LAUNCHED, p.getStatus());
        Expedition e = p.getExpedition();
        assertNotNull(e);
        // Fully outfitted
        assertEquals(20, e.getStartingMembers());
        assertEquals(20, (int)e.getCargo().get(Resource.TOOLS));
        assertEquals(4, (int)e.getCargo().get(Resource.WEAPONS));
        // Left with 12 weeks of bread; it has already eaten for the weeks
        //  it has been travelling (it sets off the week it's launched)
        assertTrue(e.getBread() <= p.getKit().get(Resource.BREAD));
        assertTrue(e.getBread() >= 20 * WEEK * (12 - e.getWeeksOut()));
        // Scouts and guards were trained for it (some may since have died)
        int scouts = e.getMembers().queryNumOfOccupation(Occupation.SCOUT);
        int guards = e.getMembers().queryNumOfOccupation(Occupation.GUARD);
        assertTrue(scouts + guards + e.getDeaths() >= 6);
        assertTrue(scouts <= 2 && guards <= 4);
        // A woodcrafter was trained to make the tools and spears
        assertTrue(tm.getTile(home).getPopulation().queryNumOfOccupation(Occupation.WOODCRAFTER) >= 1);
    }

    // A hamlet like the ones people found when a village is over its cap:
    //  only farmers and millers (no laborers), fields cleared, food put by
    private static Coordinate farmersOnlyHamlet(TileManager tm, int x, int y, int farmers, int millers)
    {
        Coordinate c = tm.getCoordinate(x, y);
        Tile t = tm.getTile(c);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), farmers);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), millers);
        t.setInfrastructureLevel(1);
        t.setFields(t.getFieldCapacity());
        t.addResource(Resource.BREAD, (farmers + millers) * WEEK * 40);
        tm.addSettlement(c);
        return c;
    }

    @Test
    public void test_orderNeedsEnoughPeople()
    {
        // Seen in a run: 13 people ordered from a hamlet of 10 adults, which
        //  sat "preparing" for years. Such an order is refused up front.
        TileManager tm = emptyGrassland(15, 15);
        Coordinate home = farmersOnlyHamlet(tm, 7, 7, 8, 2);
        int projects = tm.getProjects().size();
        assertNull(tm.orderExpedition(home, 2, 4, 7, 12, true));
        // More settlers than there are farmers, laborers and peasants
        assertNull(tm.orderExpedition(home, 1, 0, 9, 12, true));
        assertEquals(projects, tm.getProjects().size());
        // One that fits is accepted
        assertNotNull(tm.orderExpedition(home, 1, 1, 4, 12, true));
    }

    @Test
    public void test_farmersOnlyHamletCanOutfitAnExpedition()
    {
        // Seen in a run: a hamlet with no laborers was blocked for years
        //  ("Nobody can be trained as SCOUT", "Can't make TOOLS here").
        //  Training and gathering only drew on laborers and peasants. A
        //  well-fed hamlet now spares farmers for both.
        TileManager tm = emptyGrassland(31, 31);
        Coordinate home = farmersOnlyHamlet(tm, 15, 15, 20, 5);
        scatterMaterials(tm, 15, 15);
        Project p = tm.orderExpedition(home, 1, 1, 4, 12, true);
        assertNotNull(p);
        int starved = 0;
        for (int week = 0; week < 60 && p.getExpedition() == null; week++)
        {
            tm.update();
            starved += tm.getTile(home).getStarvedLastTick();
        }
        assertEquals("nobody at home starved", 0, starved);
        assertEquals(Project.Status.LAUNCHED, p.getStatus());
        Expedition e = p.getExpedition();
        assertEquals(6, e.getStartingMembers());
        assertEquals(6, (int)e.getCargo().get(Resource.TOOLS));
        assertEquals(1, (int)e.getCargo().get(Resource.WEAPONS));
    }

    @Test
    public void test_sameSeedSameRun()
    {
        // The GUI and tests use Sim.DEFAULT_SEED, so a run repeats exactly
        String[] runs = new String[2];
        for (int i = 0; i < 2; i++)
        {
            Sim.setSeed(Sim.DEFAULT_SEED);
            Sim.reset();
            TileManager tm = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png");
            Coordinate home = tm.getStartingSettlements().get(0);
            Project p = tm.orderExpedition(home, 2, 4, 14, 12, true);
            for (int w = 0; w < 40; w++) tm.update();
            runs[i] = home + " " + tm.getTile(home).getPopulation().getPopulation() + " "
                    + tm.getTile(home).getResources() + " " + p.getStatus() + " " + tm.getEventLog().size();
        }
        assertEquals(runs[0], runs[1]);
    }

    @Test
    public void test_waitsForTheLaunchOrder()
    {
        TileManager tm = emptyGrassland(31, 31);
        Coordinate home = village(tm, 15, 15);
        scatterMaterials(tm, 15, 15);
        Project p = tm.orderExpedition(home, 2, 0, 4, 2, false);
        for (int week = 0; week < 30 && p.getStatus() != Project.Status.READY; week++) tm.update();
        assertEquals(Project.Status.READY, p.getStatus());
        // Still waiting a few weeks later
        tm.update();
        tm.update();
        assertEquals(Project.Status.READY, p.getStatus());
        assertNull(p.getExpedition());
        assertNotNull(p.launch(tm));
        assertEquals(Project.Status.LAUNCHED, p.getStatus());
    }

    @Test
    public void test_cancelGivesBackWhatWasClaimed()
    {
        TileManager tm = emptyGrassland(31, 31);
        Coordinate home = village(tm, 15, 15);
        scatterMaterials(tm, 15, 15);
        Tile t = tm.getTile(home);
        Project p = tm.orderExpedition(home, 2, 4, 14, 12, true);
        tm.update();
        tm.update();
        int claimed = p.getStore().getOrDefault(Resource.BREAD, 0);
        assertTrue(claimed > 0);
        assertFalse(t.getTraining().isEmpty());
        int before = t.getResourceQuantity(Resource.BREAD);
        p.cancel(tm, "test");
        assertEquals(Project.Status.CANCELLED, p.getStatus());
        assertEquals(before + claimed, t.getResourceQuantity(Resource.BREAD));
        assertTrue(p.getStore().isEmpty());
        assertTrue(t.getTraining().isEmpty());
    }

    @Test
    public void test_blockedWithoutMaterials()
    {
        // No logs, stone or lumber anywhere: tools can't be made
        TileManager tm = emptyGrassland(31, 31);
        Coordinate home = village(tm, 15, 15);
        tm.getTile(home).extractResource(Resource.LUMBER, Integer.MAX_VALUE);
        Project p = tm.orderExpedition(home, 1, 0, 2, 2, true);
        for (int week = 0; week < 10; week++) tm.update();
        assertEquals(Project.Status.PREPARING, p.getStatus());
        boolean blocked = false;
        for (String line : p.getReport()) if (line.startsWith("BLOCKED")) blocked = true;
        assertTrue("report: " + p.getReport(), blocked);
    }

    @Test
    public void test_prefersRecipesItCanStaffQuickly()
    {
        // Metal lies around, but making metal weapons means training a
        //  weaponcrafter for many weeks; spears only need a woodcrafter
        TileManager tm = emptyGrassland(31, 31);
        Coordinate home = village(tm, 15, 15);
        scatterMaterials(tm, 15, 15);
        tm.getTile(16, 15).addResource(Resource.METAL, 500);
        Project p = tm.orderExpedition(home, 1, 2, 0, 1, true);
        tm.update();
        boolean spears = false, metal = false;
        for (Recipe r : tm.getTile(home).getProductionOrders().keySet())
        {
            if (r.name.equals("Spears")) spears = true;
            if (r.name.equals("Metal weapons")) metal = true;
        }
        assertTrue(spears);
        assertFalse(metal);
    }

    @Test
    public void test_kitHelpsTheExpedition()
    {
        Population members = new Population();
        members.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.SCOUT), 2);
        members.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.GUARD), 4);
        members.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 14);
        Map<Resource, Integer> cargo = new EnumMap<Resource, Integer>(Resource.class);
        cargo.put(Resource.WEAPONS, 4);
        Expedition armed = new Expedition(1, new Coordinate(0, 0), members, 0, cargo);
        assertEquals(0.6, armed.getGuardProtection(), 1e-9);
        assertEquals(Expedition.SURVEY_MINUTES / 2, armed.getSurveyMinutes(), 1e-9);
        assertEquals(Expedition.SIGHT_RADIUS + 2, armed.getSightRadius());
        // Guards without weapons don't protect anyone
        Expedition unarmed = new Expedition(2, new Coordinate(0, 0), members, 0);
        assertEquals(0.0, unarmed.getGuardProtection(), 1e-9);
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(ProjectTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
