import java.util.*;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import org.junit.Before;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

// Building up infrastructure, the ring rule, upkeep, and population caps
public class InfrastructureTest
{
    private static final int WEEK = Population.BREAD_PER_WEEK;

    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        Sim.reset();
    }

    // All grassland, nothing lying around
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
    public void test_ringRule()
    {
        TileManager tm = grassland(5, 5);
        Coordinate c = tm.getCoordinate(2, 2);
        // Level 1 only needs neighbours at 0
        assertTrue(Infrastructure.ringAllows(tm, c, 1));
        // Level 2 needs all 4 sides at 1
        assertTrue(!Infrastructure.ringAllows(tm, c, 2));
        assertEquals(4, Infrastructure.ringBlockers(tm, c, 2).size());
        tm.getTile(2, 1).setInfrastructureLevel(1);
        tm.getTile(2, 3).setInfrastructureLevel(1);
        tm.getTile(1, 2).setInfrastructureLevel(1);
        assertTrue(!Infrastructure.ringAllows(tm, c, 2));
        tm.getTile(3, 2).setInfrastructureLevel(1);
        assertTrue(Infrastructure.ringAllows(tm, c, 2));
        // Diagonals don't count, and the map edge doesn't either
        Coordinate corner = tm.getCoordinate(0, 0);
        assertEquals(2, Infrastructure.ringNeighbours(tm, corner).size());
    }

    @Test
    public void test_seaDoesNotCount()
    {
        Tile.TileType[][] g = new Tile.TileType[3][3];
        for (Tile.TileType[] col : g) Arrays.fill(col, Tile.TileType.SEA);
        g[1][1] = Tile.TileType.GRASSLAND;
        g[1][0] = Tile.TileType.GRASSLAND;
        TileManager tm = new TileManager(g);
        assertEquals(1, Infrastructure.ringNeighbours(tm, tm.getCoordinate(1, 1)).size());
        tm.getTile(1, 0).setInfrastructureLevel(1);
        assertTrue(Infrastructure.ringAllows(tm, tm.getCoordinate(1, 1), 2));
    }

    @Test
    public void test_villageBuildsLevelOne()
    {
        // A small village with spare hands, plenty of food, and the
        //  materials lying around it
        TileManager tm = grassland(9, 9);
        Coordinate home = tm.getCoordinate(4, 4);
        Tile t = tm.getTile(home);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 10);
        t.getPopulation().setRandomnessOverride(true);
        t.getPolicy().getOccFrom().clear();
        t.addResource(Resource.BREAD, 10 * WEEK * 60);
        for (int dx = -2; dx <= 2; dx++)
            for (int dy = -2; dy <= 2; dy++)
                if (dx != 0 || dy != 0)
                {
                    tm.getTile(4 + dx, 4 + dy).addResource(Resource.LOGS, 2);
                    tm.getTile(4 + dx, 4 + dy).addResource(Resource.STONE, 2);
                }
        t.setAutoUpgrade(true);
        tm.addSettlement(home);
        assertEquals(0, t.getInfrastructureLevel());
        for (int w = 0; w < 52 && t.getInfrastructureLevel() == 0; w++) tm.update();
        assertEquals(1, t.getInfrastructureLevel());
        // The materials were used up, and the crew went back to work
        assertEquals(0, t.getReserved(Occupation.LABORER) - t.getReservedBy("Upkeep").getOrDefault(Occupation.LABORER, 0));
        Project p = null;
        for (Project q : tm.getProjects()) if (q.getKind() == Project.Kind.INFRASTRUCTURE) p = q;
        assertNotNull(p);
        assertEquals(Project.Status.COMPLETED, p.getStatus());
        assertTrue(p.getLaborDone() >= Infrastructure.labor(1));
        // Level 2 can't start: the neighbours are still at 0
        tm.update();
        assertNull(tm.getConstruction(home));
    }

    @Test
    public void test_crewDoesNotWork()
    {
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 6);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 4);
        // Spare workers go first, farmers only when allowed
        assertEquals(6, t.reserveWorkers("crew", 8, false));
        assertEquals(0, t.getAvailable(Occupation.LABORER));
        assertEquals(4, t.getAvailable(Occupation.FARMER));
        assertEquals(8, t.reserveWorkers("crew", 8, true));
        assertEquals(2, t.getAvailable(Occupation.FARMER));
        t.releaseReserved("crew");
        assertEquals(6, t.getAvailable(Occupation.LABORER));
    }

    @Test
    public void test_campCrewsComeFromAnyone()
    {
        // Seen in a 110-year run: lumber camps (all lumberjacks, miners and
        //  woodcrafters) could never build or keep up level 1
        Tile t = new Tile(Tile.TileType.HILLS);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK), 2);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.WOODCRAFTER), 2);
        t.setSpecialty(Occupation.LUMBERJACK);
        // Crafters first...
        assertEquals(2, t.reserveWorkers("crew", 2, false));
        assertEquals(0, t.getAvailable(Occupation.WOODCRAFTER));
        assertEquals(2, t.getAvailable(Occupation.LUMBERJACK));
        // ...then the trade job, leaving at least one at it
        assertEquals(3, t.reserveWorkers("crew", 4, false));
        assertEquals(1, t.getAvailable(Occupation.LUMBERJACK));
    }

    @Test
    public void test_idleMillersFindWork()
    {
        // Seen in a 110-year run: villages with as many millers as farmers
        //  and no wheat for them. At the end of the year the extra millers
        //  farm the free fields or become laborers.
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 20);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 20);
        t.getPopulation().setRandomnessOverride(true);
        t.setInfrastructureLevel(1);
        t.setFields(30);
        t.addResource(Resource.BREAD, 40 * Population.BREAD_PER_WEEK * 30);
        // The last week of the year
        for (int w = 0; w < Sim.WEEKS_PER_YEAR - 1; w++) Sim.advance();
        t.update();
        int millers = t.getPopulation().queryNumOfOccupation(Occupation.MILLER);
        int farmers = t.getPopulation().queryNumOfOccupation(Occupation.FARMER);
        int laborers = t.getPopulation().queryNumOfOccupation(Occupation.LABORER);
        assertTrue("millers " + millers, millers < 20);
        // Most of the 10 free fields are taken (as many as leaves enough
        //  millers for the extra wheat)
        assertTrue("farmers " + farmers, farmers >= 26 && farmers <= 30);
        assertEquals(40, millers + farmers + laborers);
        // Enough millers are left for the wheat 30 farmers grow
        double bread_per_miller = OccupationManager.getRecipeRatePerTick(Resource.BREAD, 1);
        double wheat_per_farmer = OccupationManager.base_harvest_rates.get(Occupation.FARMER).get(Resource.WHEAT)
                                  / (double)Sim.WEEKS_PER_YEAR * 0.75 * OccupationManager.productionFactor(1);
        assertTrue("millers " + millers, millers * bread_per_miller >= farmers * wheat_per_farmer);
    }

    @Test
    public void test_workersWithNothingToDoBecomeLaborers()
    {
        // Seen in a 247-year run: a village with 8 lumberjacks on grassland
        //  and 15 charcoal burners with no logs starved, because none of them
        //  could switch straight to a food job
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 10);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 4);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK), 8);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.CHARCOALER), 5);
        t.getPopulation().setRandomnessOverride(true);
        t.setInfrastructureLevel(1);
        t.setFields(40);
        t.addResource(Resource.BREAD, 27 * Population.BREAD_PER_WEEK * 30);
        for (int w = 0; w < Sim.WEEKS_PER_YEAR - 1; w++) Sim.advance();
        t.update();
        // No trees to cut here: all the lumberjacks go; one charcoal burner
        //  stays in case a project orders charcoal
        assertEquals(0, t.getPopulation().queryNumOfOccupation(Occupation.LUMBERJACK));
        assertEquals(1, t.getPopulation().queryNumOfOccupation(Occupation.CHARCOALER));
        assertEquals(27, t.getPopulation().getAdultCount());
        // A village's trade job is never touched
        Tile camp = new Tile(Tile.TileType.GRASSLAND);
        camp.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK), 3);
        camp.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 3);
        camp.setSpecialty(Occupation.LUMBERJACK);
        camp.addResource(Resource.BREAD, 10000);
        camp.update();
        assertEquals(3, camp.getPopulation().queryNumOfOccupation(Occupation.LUMBERJACK));
    }

    @Test
    public void test_overflowMovesPeopleOut()
    {
        TileManager tm = grassland(5, 5);
        Coordinate home = tm.getCoordinate(2, 2);
        Tile t = tm.getTile(home);
        // Level 0 holds 60; 80 farmers is too many
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 80);
        t.addResource(Resource.BREAD, 8000);
        tm.addSettlement(home);
        tm.overflow(home);
        int cap = Infrastructure.popCap(0);
        assertTrue(t.getPopulation().getPopulation() <= cap);
        // They went to one side neighbour, which is now settled and part of
        //  the same settlement: the bread is shared, not split
        Coordinate dest = null;
        for (Coordinate n : Infrastructure.ringNeighbours(tm, home))
        {
            if (tm.getTile(n).getPopulation().getPopulation() > 0) dest = n;
        }
        assertNotNull(dest);
        assertTrue(tm.isSettlement(dest));
        assertTrue(tm.getTile(dest).getAutoUpgrade());
        int moved = tm.getTile(dest).getPopulation().getPopulation();
        assertEquals(80, moved + t.getPopulation().getPopulation());
        assertTrue(tm.settlementOf(dest) == tm.settlementOf(home));
        assertEquals(8000, tm.getTile(dest).getResourceQuantity(Resource.BREAD));
        assertEquals(8000, t.getResourceQuantity(Resource.BREAD));
        // Not again straight away
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 30);
        tm.overflow(home);
        assertEquals(moved, tm.getTile(dest).getPopulation().getPopulation()
                            + countOthers(tm, home, dest));
    }

    private static int countOthers(TileManager tm, Coordinate home, Coordinate dest)
    {
        int n = 0;
        for (Coordinate c : Infrastructure.ringNeighbours(tm, home))
        {
            if (c != dest) n += tm.getTile(c).getPopulation().getPopulation();
        }
        return n;
    }

    @Test
    public void test_disrepairCostsALevel()
    {
        // A level 2 tile with nobody to keep it up and no materials (anyone
        //  living there would pitch in, even millers)
        TileManager tm = grassland(5, 5);
        Coordinate c = tm.getCoordinate(2, 2);
        Tile t = tm.getTile(c);
        t.setInfrastructureLevel(2);
        tm.addSettlement(c);
        int weeks = 0;
        while (t.getInfrastructureLevel() == 2 && weeks < 100)
        {
            tm.payUpkeep(c);
            weeks++;
        }
        assertEquals(1, t.getInfrastructureLevel());
        assertEquals((int)Infrastructure.DISREPAIR_WEEKS, weeks);
    }

    @Test
    public void test_upkeepPaidKeepsTheLevel()
    {
        TileManager tm = grassland(5, 5);
        Coordinate c = tm.getCoordinate(2, 2);
        Tile t = tm.getTile(c);
        t.setInfrastructureLevel(2);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 5);
        t.addResource(Resource.LOGS, 100);
        t.addResource(Resource.STONE, 100);
        tm.addSettlement(c);
        for (int w = 0; w < 2 * Sim.WEEKS_PER_YEAR; w++) tm.payUpkeep(c);
        assertEquals(2, t.getInfrastructureLevel());
        assertEquals(0.0, t.getDisrepair(), 1e-9);
        // Two years of level 2 upkeep: 8 logs and 20 stone
        assertEquals(92, t.getResourceQuantity(Resource.LOGS), 1);
        assertEquals(80, t.getResourceQuantity(Resource.STONE), 1);
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(InfrastructureTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
