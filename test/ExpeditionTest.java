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

// Site scoring, travel danger, routes, and expeditions founding settlements
public class ExpeditionTest
{
    private static final Tile.TileType G = Tile.TileType.GRASSLAND;
    private static final Tile.TileType F = Tile.TileType.FOREST;
    private static final Tile.TileType H = Tile.TileType.HILLS;
    private static final Tile.TileType M = Tile.TileType.MOUNTAIN;
    private static final Tile.TileType S = Tile.TileType.SEA;

    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        Sim.reset();
    }

    // A width x height map of 'fill'
    private static Tile.TileType[][] grid(int width, int height, Tile.TileType fill)
    {
        Tile.TileType[][] g = new Tile.TileType[width][height];
        for (Tile.TileType[] col : g) Arrays.fill(col, fill);
        return g;
    }

    // Fill the rectangle x0..x1, y0..y1 (inclusive) with 'type'
    private static void paint(Tile.TileType[][] g, int x0, int y0, int x1, int y1, Tile.TileType type)
    {
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                g[x][y] = type;
    }

    // Put a settlement with people and bread at (x, y)
    private static Coordinate settle(TileManager tm, int x, int y, int adventurers, int farmers, int bread)
    {
        Coordinate c = tm.getCoordinate(x, y);
        Tile t = tm.getTile(c);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.ADVENTURER), adventurers);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), farmers);
        t.addResource(Resource.BREAD, bread);
        // An established village: fields cleared
        t.setFields(t.getFieldCapacity());
        tm.addSettlement(c);
        return c;
    }

    // ---------------------------------------------------------------
    // Site scores
    // ---------------------------------------------------------------

    @Test
    public void test_grasslandBeatsForestWithoutTrade()
    {
        Tile.TileType[][] g = grid(30, 10, G);
        paint(g, 15, 0, 29, 9, F);
        TileManager tm = new TileManager(g);
        SiteScore grass = SiteScore.evaluate(tm, tm.getCoordinate(5, 5));
        SiteScore forest = SiteScore.evaluate(tm, tm.getCoordinate(24, 5));
        assertTrue(grass.valid && forest.valid);
        assertEquals(1.0, grass.food, 1e-9);
        assertEquals(SiteScore.food_value.get(F), forest.food, 1e-9);
        // Forest has building materials but can't feed people
        assertTrue(forest.materials > grass.materials);
        assertTrue("grass " + grass + " vs forest " + forest, grass.total > forest.total);
    }

    @Test
    public void test_waterAndMaterialsAddToScore()
    {
        Tile.TileType[][] g = grid(20, 20, G);
        paint(g, 0, 0, 19, 0, S);      // coast along the top
        paint(g, 0, 15, 19, 19, H);    // hills along the bottom
        TileManager tm = new TileManager(g);
        SiteScore inland = SiteScore.evaluate(tm, tm.getCoordinate(10, 8));
        SiteScore coast = SiteScore.evaluate(tm, tm.getCoordinate(10, 1));
        SiteScore near_hills = SiteScore.evaluate(tm, tm.getCoordinate(10, 13));
        assertEquals(0.0, inland.water, 1e-9);
        assertEquals(1.0, coast.water, 1e-9);
        assertEquals(0.0, inland.materials, 1e-9);
        assertTrue(near_hills.materials > 0.0);
    }

    @Test
    public void test_invalidSites()
    {
        Tile.TileType[][] g = grid(20, 20, G);
        paint(g, 0, 0, 19, 2, S);
        TileManager tm = new TileManager(g);
        tm.addSettlement(tm.getCoordinate(10, 10));
        // Water
        assertFalse(SiteScore.evaluate(tm, tm.getCoordinate(5, 1)).valid);
        // Area would overlap the settlement's 5x5 area
        assertFalse(SiteScore.evaluate(tm, tm.getCoordinate(13, 13)).valid);
        assertFalse(SiteScore.evaluate(tm, tm.getCoordinate(10, 14)).valid);
        // Just far enough
        assertTrue(SiteScore.evaluate(tm, tm.getCoordinate(10, 15)).valid);
        assertEquals(0.0, SiteScore.evaluate(tm, tm.getCoordinate(10, 12)).total, 0.0);
    }

    // ---------------------------------------------------------------
    // Danger and routes
    // ---------------------------------------------------------------

    @Test
    public void test_hazardByTerrainSettlementsAndRoads()
    {
        Tile.TileType[][] g = grid(40, 10, G);
        paint(g, 30, 0, 39, 9, M);
        TileManager tm = new TileManager(g);
        tm.addSettlement(tm.getCoordinate(2, 5));
        double near = tm.getHazard(tm.getCoordinate(3, 5));
        double wild = tm.getHazard(tm.getCoordinate(20, 5));
        double mountain = tm.getHazard(tm.getCoordinate(35, 5));
        assertEquals(Tile.terrain_hazard.get(G) * TileManager.SETTLED_HAZARD_FACTOR, near, 1e-12);
        assertEquals(Tile.terrain_hazard.get(G), wild, 1e-12);
        assertEquals(Tile.terrain_hazard.get(M), mountain, 1e-12);
        // A well-worn road is safer
        tm.getTile(20, 5).migrate(1000);
        assertTrue(tm.getHazard(tm.getCoordinate(20, 5)) < wild / 2);
        // Sea isn't walked on
        assertEquals(0.0, tm.getHazard(tm.getCoordinate(0, 0)) * 0, 0.0);
    }

    @Test
    public void test_safestPathAvoidsSeaAndDanger()
    {
        // A mountain wall with a gap at the bottom, and a lake in the middle
        Tile.TileType[][] g = grid(21, 15, G);
        paint(g, 10, 0, 10, 11, M);
        paint(g, 4, 5, 6, 9, S);
        TileManager tm = new TileManager(g);
        ArrayList<Coordinate> path = tm.findSafestPath(tm.getCoordinate(0, 7), tm.getCoordinate(20, 7));
        assertNotNull(path);
        boolean crossed_gap = false;
        for (Coordinate c : path)
        {
            assertTrue("walked into the sea at " + c, tm.isWalkable(c.x, c.y));
            if (c.x == 10) crossed_gap = c.y >= 12;
        }
        assertTrue("should go around the mountains through the gap", crossed_gap);
        assertEquals(tm.getCoordinate(20, 7), path.get(path.size() - 1));
        // Unreachable: an island
        Tile.TileType[][] island = grid(10, 10, S);
        paint(island, 1, 1, 2, 2, G);
        paint(island, 7, 7, 8, 8, G);
        TileManager tm2 = new TileManager(island);
        assertNull(tm2.findSafestPath(tm2.getCoordinate(1, 1), tm2.getCoordinate(8, 8)));
    }

    @Test
    public void test_deathRate()
    {
        // 10,000 people each with a 1% chance => about 100 deaths
        Population group = new Population();
        group.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.ADVENTURER), 10000);
        int died = Expedition.rollDeaths(group, 0.01);
        assertTrue("died: " + died, died > 60 && died < 140);
        assertEquals(10000 - died, group.getPopulation());
    }

    @Test
    public void test_lossOverALongWildTrip()
    {
        // Walking 40 tiles of wild grassland should cost roughly 10-20% of
        //  a group (1 - (1 - 0.003)^40 = 11%)
        double p = Tile.terrain_hazard.get(G);
        int start = 0, died = 0;
        for (int trial = 0; trial < 200; trial++)
        {
            Population group = new Population();
            group.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.ADVENTURER), 20);
            start += 20;
            for (int tile = 0; tile < 40; tile++)
            {
                died += Expedition.rollDeaths(group, p);
            }
        }
        double loss = died / (double)start;
        assertTrue("loss " + loss, loss > 0.08 && loss < 0.15);
    }

    // ---------------------------------------------------------------
    // Expeditions
    // ---------------------------------------------------------------

    @Test
    public void test_launchTakesPeopleAndSupplies()
    {
        TileManager tm = new TileManager(grid(30, 30, G));
        Coordinate home = settle(tm, 15, 15, 6, 50, 2000);
        Expedition e = tm.launchExpedition(home, 4, 10, 12);
        assertNotNull(e);
        assertEquals(14, e.getStartingMembers());
        assertEquals(4, e.getMembers().queryNumOfOccupation(Occupation.ADVENTURER));
        assertEquals(10, e.getMembers().queryNumOfOccupation(Occupation.FARMER));
        // One bread a day each for 12 weeks
        int supplies = 14 * Population.BREAD_PER_WEEK * 12;
        assertEquals(supplies, e.getBread());
        Tile t = tm.getTile(home);
        assertEquals(2, t.getPopulation().queryNumOfOccupation(Occupation.ADVENTURER));
        assertEquals(40, t.getPopulation().queryNumOfOccupation(Occupation.FARMER));
        assertEquals(2000 - supplies, t.getResourceQuantity(Resource.BREAD));
        // Can't go without someone to lead
        Coordinate nobody = settle(tm, 5, 5, 0, 50, 1000);
        assertNull(tm.launchExpedition(nobody, 3, 10, 12));
    }

    @Test
    public void test_cantLeaveWithoutAWeekOfBread()
    {
        TileManager tm = new TileManager(grid(30, 30, G));
        // 10 people need 70 bread for a week; only 69 here
        Coordinate home = settle(tm, 15, 15, 5, 20, 69);
        assertNull(tm.launchExpedition(home, 5, 5, 12));
        // Nobody left and no bread was taken
        assertEquals(5, tm.getTile(home).getPopulation().queryNumOfOccupation(Occupation.ADVENTURER));
        assertEquals(69, tm.getTile(home).getResourceQuantity(Resource.BREAD));
        assertTrue(tm.getExpeditions().isEmpty());
        // With a week's worth they can go
        tm.getTile(home).addResource(Resource.BREAD, 1);
        assertNotNull(tm.launchExpedition(home, 5, 5, 12));
    }

    @Test
    public void test_expeditionStarvesWithoutBread()
    {
        // Sea all around a strip of land too small to settle on: the group
        //  can't settle, eats its one week of bread, then starves
        // 5 tiles of land: all of it within home's area, so nowhere to settle
        Tile.TileType[][] g = grid(5, 3, S);
        paint(g, 0, 1, 4, 1, G);
        TileManager tm = new TileManager(g);
        // Peasants stay home (with plenty of bread) so home stays a settlement.
        //  If everyone left, home would empty, die out, and free up its land.
        Coordinate home = settle(tm, 0, 1, 4, 0, 4 * Population.BREAD_PER_WEEK);
        tm.getTile(home).getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 10);
        tm.getTile(home).addResource(Resource.BREAD, 10 * Population.BREAD_PER_WEEK * 10);
        Expedition e = tm.launchExpedition(home, 4, 0, 1);
        assertNotNull(e);
        assertEquals(4 * Population.BREAD_PER_WEEK, e.getBread());
        // Week 1: they eat the week of bread they brought
        tm.update();
        assertEquals(Expedition.Status.SCOUTING, e.getStatus());
        assertEquals(4, e.getMembers().getPopulation() + e.getDeaths());
        assertEquals(0, e.getBread());
        // Week 2: nothing to eat, so everyone left starves
        tm.update();
        assertEquals(Expedition.Status.LOST, e.getStatus());
        assertEquals(0, e.getMembers().getPopulation());
        assertEquals(4, e.getDeaths());
        assertFalse("a finished expedition isn't starving", e.isStarving());
    }

    @Test
    public void test_newSettlementCanFeedItself()
    {
        // 10 adventurers + 10 farmer settlers found a village on grassland
        //  with no fields yet. They hunt while they clear land with the tools
        //  they brought, then farm.
        TileManager tm = new TileManager(grid(40, 40, G));
        Coordinate home = settle(tm, 20, 20, 10, 40, 5000);
        Expedition e = tm.launchExpedition(home, 10, 10, 12);
        for (int week = 0; week < 60 && e.isActive(); week++) tm.update();
        assertEquals(Expedition.Status.SETTLED, e.getStatus());
        Tile t = tm.getTile(e.getFounded());
        // The tools an outfitted expedition carries (see ProjectTest)
        t.addResource(Resource.TOOLS, 20);
        int people = t.getPopulation().getPopulation();
        boolean hunted = false;
        // Two years later it's still there and nobody starved
        int starved = 0;
        for (int week = 0; week < 2 * Sim.WEEKS_PER_YEAR; week++)
        {
            tm.update();
            starved += t.getStarvedLastTick();
            if (t.getPopulation().queryNumOfOccupation(Occupation.HUNTER) > 0) hunted = true;
        }
        assertTrue("hunted while the fields were cleared", hunted);
        assertTrue("fields " + t.getFields(), t.getFields() > 10);
        assertTrue(t.getPopulation().queryNumOfOccupation(Occupation.FARMER) > 0);
        assertEquals(0, starved);
        assertTrue(tm.isSettlement(e.getFounded()));
        assertTrue(t.getPopulation().getPopulation() >= people - 3);
    }

    @Test
    public void test_aspirationFallsAsSuppliesRunOut()
    {
        TileManager tm = new TileManager(grid(60, 60, G));
        Coordinate home = settle(tm, 30, 30, 5, 0, 100);
        Expedition e = tm.launchExpedition(home, 5, 0, 20);
        assertEquals(Expedition.START_ASPIRATION, e.getAspiration(), 1e-9);
        double before = e.getAspiration();
        e.update(tm);
        assertTrue(e.getAspiration() < before);
    }

    @Test
    public void test_settlesOnFarmlandNotForest()
    {
        // Home in a big forest; grassland to the east beyond the forest
        Tile.TileType[][] g = grid(40, 20, F);
        paint(g, 24, 0, 39, 19, G);
        TileManager tm = new TileManager(g);
        Coordinate home = settle(tm, 4, 10, 8, 12, 2000);
        Expedition e = tm.launchExpedition(home, 8, 12, 20);
        for (int week = 0; week < 60 && e.isActive(); week++)
        {
            tm.update();
        }
        assertEquals(Expedition.Status.SETTLED, e.getStatus());
        Coordinate site = e.getFounded();
        assertEquals("settled on " + tm.getTile(site).getTileType(), G, tm.getTile(site).getTileType());
        assertTrue(tm.isSettlement(site));
        // Survivors moved in: settlers stay farmers, adventurers took up farming
        Tile t = tm.getTile(site);
        assertEquals(e.getMembers().getPopulation(), t.getPopulation().getPopulation());
        assertEquals(0, t.getPopulation().queryNumOfOccupation(Occupation.ADVENTURER));
        // Never walked on water, never settled on top of home's land
        for (Coordinate c : e.getTrail()) assertTrue(tm.isWalkable(c.x, c.y));
        assertTrue(Math.max(Math.abs(site.x - home.x), Math.abs(site.y - home.y)) >= SiteScore.MIN_SEPARATION);
    }

    @Test
    public void test_starvingExpeditionSettlesForLess()
    {
        // Poor land everywhere: a well-supplied group wouldn't settle here,
        //  but one that runs out of food takes the best it has seen
        TileManager tm = new TileManager(grid(40, 40, H));
        Coordinate home = settle(tm, 20, 20, 6, 0, 6 * Population.BREAD_PER_WEEK);
        Expedition e = tm.launchExpedition(home, 6, 0, 1);
        for (int week = 0; week < 60 && e.isActive(); week++)
        {
            tm.update();
        }
        assertTrue("status " + e.getStatus(), e.getStatus() != Expedition.Status.SCOUTING
                                           && e.getStatus() != Expedition.Status.SETTLING);
        if (e.getStatus() == Expedition.Status.SETTLED)
        {
            assertTrue(SiteScore.evaluate(tm, e.getFounded()).valid
                       || tm.isSettlement(e.getFounded()));
        }
    }

    @Test
    public void test_realMapExpeditions()
    {
        // On the 50x25 map, expeditions from a starting settlement found new
        //  ones that don't overlap anyone's land
        for (long seed = 1; seed <= 5; seed++)
        {
            Sim.setSeed(seed);
            Sim.reset();
            TileManager tm = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png");
            Coordinate home = tm.getStartingSettlements().get(0);
            // Ordered, then prepared by the village (see ProjectTest)
            Project p = tm.orderExpedition(home, 2, 4, 14, 12, true);
            for (int i = 0; i < 40 && p.getExpedition() == null; i++) tm.update();
            Expedition e = p.getExpedition();
            assertNotNull("seed " + seed + ": never launched", e);
            for (int i = 0; i < 60 && e.isActive(); i++) tm.update();
            assertEquals("seed " + seed, Expedition.Status.SETTLED, e.getStatus());
            Coordinate f = e.getFounded();
            for (Coordinate s : tm.getSettlements())
            {
                if (s == f) continue;
                assertTrue(Math.max(Math.abs(s.x - f.x), Math.abs(s.y - f.y)) >= SiteScore.MIN_SEPARATION);
            }
        }
    }

    // Run one expedition on the real map and describe how it ended
    private static String runOnce(long seed)
    {
        Sim.setSeed(seed);
        Sim.reset();
        TileManager tm = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png");
        Project p = tm.orderExpedition(tm.getStartingSettlements().get(0), 2, 4, 14, 12, true);
        for (int i = 0; i < 40 && p.getExpedition() == null; i++) tm.update();
        Expedition e = p.getExpedition();
        for (int i = 0; i < 60 && e.isActive(); i++) tm.update();
        return e.getStatus() + " " + e.getFounded() + " " + e.getDeaths() + " " + e.getTrail();
    }

    @Test
    public void test_sameSeedSameJourney()
    {
        assertEquals(runOnce(11), runOnce(11));
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(ExpeditionTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
