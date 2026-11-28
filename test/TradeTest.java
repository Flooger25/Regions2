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

// Trade between settlements, materials growing back, harvesting, and
//  expeditions sent to find a resource
public class TradeTest
{
    private static final int WEEK = Population.BREAD_PER_WEEK;

    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        Sim.reset();
    }

    // A map of grassland, with HILLS from column 'hills_from' (-1: none).
    //  Nothing lying around, and nothing grows back.
    private static TileManager map(int w, int h, int hills_from)
    {
        Tile.TileType[][] g = new Tile.TileType[w][h];
        for (int x = 0; x < w; x++)
            for (int y = 0; y < h; y++)
                g[x][y] = (hills_from >= 0 && x >= hills_from) ? Tile.TileType.HILLS : Tile.TileType.GRASSLAND;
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

    private static Coordinate settle(TileManager tm, int x, int y, Occupation job, int n, int bread_weeks)
    {
        Coordinate c = tm.getCoordinate(x, y);
        Tile t = tm.getTile(c);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, job), n);
        t.setFields(t.getFieldCapacity());
        t.addResource(Resource.BREAD, t.getPopulation().getBreadNeededPerWeek() * bread_weeks);
        tm.addSettlement(c);
        return c;
    }

    // Let a week pass for trade alone
    private static void tradeWeek(TileManager tm)
    {
        tm.getTrade().step(tm);
        Sim.advance();
    }

    @Test
    public void test_buyOrderFilledAndPaidInFood()
    {
        TileManager tm = map(20, 5, -1);
        Coordinate seller = settle(tm, 2, 2, Occupation.LABORER, 10, 20);
        Coordinate buyer = settle(tm, 12, 2, Occupation.LABORER, 10, 20);
        tm.getTile(seller).addResource(Resource.STONE, 100);
        int seller_bread = tm.getTile(seller).getResourceQuantity(Resource.BREAD);
        int buyer_bread = tm.getTile(buyer).getResourceQuantity(Resource.BREAD);
        tm.getTrade().post(buyer, Resource.STONE, 30);
        tradeWeek(tm);
        // The stone left the seller and the bread left the buyer...
        assertEquals(70, tm.getTile(seller).getResourceQuantity(Resource.STONE));
        int price = (int)Math.ceil(30 * Trade.VALUE.get(Resource.STONE));
        assertEquals(buyer_bread - price, tm.getTile(buyer).getResourceQuantity(Resource.BREAD));
        // ...and both are on the road: 10 tiles at 5 a week
        assertEquals(30, tm.getTrade().inTransit(buyer, Resource.STONE));
        assertEquals(0, tm.getTile(buyer).getResourceQuantity(Resource.STONE));
        // Not ordered again while it's on its way
        tm.getTrade().post(buyer, Resource.STONE, 30);
        tradeWeek(tm);
        assertEquals(70, tm.getTile(seller).getResourceQuantity(Resource.STONE));
        // Arrived
        tradeWeek(tm);
        assertEquals(30, tm.getTile(buyer).getResourceQuantity(Resource.STONE));
        assertEquals(seller_bread + price, tm.getTile(seller).getResourceQuantity(Resource.BREAD));
    }

    @Test
    public void test_sellersKeepWhatTheyNeedAndRangeIsLimited()
    {
        TileManager tm = map(40, 5, -1);
        Coordinate seller = settle(tm, 2, 2, Occupation.LABORER, 10, 20);
        Coordinate near = settle(tm, 10, 2, Occupation.LABORER, 10, 20);
        Coordinate far = settle(tm, 2 + (int)Trade.TRADE_RANGE + 5, 2, Occupation.LABORER, 10, 20);
        tm.getTile(seller).addResource(Resource.STONE, 50);
        // A level 2 village keeps a year of its stone upkeep
        tm.getTile(seller).setInfrastructureLevel(2);
        int keep = Infrastructure.upkeepPerYear(2).get(Resource.STONE);
        assertEquals(50 - keep, Trade.surplus(tm, seller, Resource.STONE));
        // Too far away to trade with
        tm.getTrade().post(far, Resource.STONE, 10);
        tradeWeek(tm);
        assertEquals(50, tm.getTile(seller).getResourceQuantity(Resource.STONE));
        assertTrue(!Trade.producedNearby(tm, far, Resource.STONE));
        // Within range: only the surplus is sold
        tm.getTrade().post(near, Resource.STONE, 100);
        tradeWeek(tm);
        assertEquals(keep, tm.getTile(seller).getResourceQuantity(Resource.STONE));
    }

    @Test
    public void test_hungryVillageSellsGoodsForFood()
    {
        // A quarry short of food buys bread, paying with its stone
        TileManager tm = map(20, 5, 10);
        Coordinate farm = settle(tm, 3, 2, Occupation.FARMER, 30, 30);
        Coordinate quarry = settle(tm, 12, 2, Occupation.MINER, 10, 1);
        tm.getTile(quarry).addResource(Resource.STONE, 200);
        tm.postFoodOrders();
        tradeWeek(tm);
        assertTrue(tm.getTrade().inTransit(quarry, Resource.BREAD) > 0);
        assertTrue(tm.getTile(quarry).getResourceQuantity(Resource.STONE) < 200);
        assertTrue(tm.getTrade().inTransit(farm, Resource.STONE) > 0);
    }

    @Test
    public void test_materialsGrowBack()
    {
        // A forest whose land holds 500 logs, all of them cut
        Tile t = new Tile(Tile.TileType.FOREST);
        int cap = 500;
        t.setNatural(Resource.LOGS, cap);
        // A map tile records what its land holds when it's made
        Tile mapped = new Tile(Tile.TileType.MOUNTAIN, new Coordinate(0, 0));
        assertEquals(mapped.getResourceQuantity(Resource.STONE), mapped.getNatural(Resource.STONE));
        for (int w = 0; w < Sim.WEEKS_PER_YEAR; w++) t.update();
        // About a tenth comes back in a year, and never more than there was
        assertEquals(cap * Tile.REGROWTH_PER_YEAR.get(Resource.LOGS), t.getResourceQuantity(Resource.LOGS), cap * 0.03 + 2);
        for (int w = 0; w < 30 * Sim.WEEKS_PER_YEAR; w++) t.update();
        assertTrue(t.getResourceQuantity(Resource.LOGS) <= cap);
    }

    @Test
    public void test_villageOnHillsTrainsMiners()
    {
        // A village on hills that needs more stone than is lying around
        //  trains miners, who quarry it every week
        TileManager tm = map(15, 15, 0);
        Coordinate home = settle(tm, 7, 7, Occupation.LABORER, 30, 40);
        Tile t = tm.getTile(home);
        t.setAutoUpgrade(true);
        t.setInfrastructureLevel(1);
        // Pretend the neighbours are built up, so level 2 (100 STONE) can start
        for (Coordinate n : Infrastructure.ringNeighbours(tm, home)) tm.getTile(n).setInfrastructureLevel(1);
        t.addResource(Resource.LUMBER, 150);
        t.addResource(Resource.TOOLS, 20);
        for (int w = 0; w < 30; w++) tm.update();
        assertTrue("miners", t.getPopulation().queryNumOfOccupation(Occupation.MINER) > 0);
        int stone_before = t.getResourceQuantity(Resource.STONE);
        Project p = tm.getConstruction(home);
        int stored = p == null ? 0 : p.getStore().getOrDefault(Resource.STONE, 0);
        for (int w = 0; w < 10; w++) tm.update();
        Project q = tm.getConstruction(home);
        int stored_after = q == null ? Infrastructure.materials(2).get(Resource.STONE) : q.getStore().getOrDefault(Resource.STONE, 0);
        assertTrue("stone is being quarried", t.getResourceQuantity(Resource.STONE) + stored_after > stone_before + stored);
    }

    @Test
    public void test_noLandNoExpedition()
    {
        // All grassland: running out of stone can't be fixed by an expedition
        TileManager tm = map(30, 15, -1);
        Coordinate home = settle(tm, 7, 7, Occupation.FARMER, 60, 60);
        tm.getTile(home).setAutoExpeditions(true);
        for (int w = 0; w < TileManager.RESOURCE_SEARCH_WEEKS + 2; w++)
        {
            tm.getTrade().post(home, Resource.STONE, 10);
            tm.getTrade().step(tm);
            tm.resourceExpeditions();
            Sim.advance();
        }
        assertEquals(0, tm.getProjects().size());
        boolean said = false;
        for (String e : tm.getEventLog()) if (e.contains("no land within")) said = true;
        assertTrue(said);
    }

    @Test
    public void test_runningOutOfStoneFoundsAQuarryThatTrades()
    {
        // The whole story: a village needs stone for its upkeep, has none
        //  around it and nobody to buy from, so it sends an expedition to
        //  the hills 12 tiles east. The settlers found a quarry there, and
        //  the quarry sells its stone back to the village for bread.
        TileManager tm = map(40, 15, 20);
        Coordinate home = settle(tm, 8, 7, Occupation.FARMER, 70, 60);
        Tile t = tm.getTile(home);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 20);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 30);
        t.addResource(Resource.BREAD, 130 * WEEK * 30);
        t.addResource(Resource.LOGS, 200);
        t.addResource(Resource.LUMBER, 300);
        t.addResource(Resource.STONE, 40);
        t.addResource(Resource.TOOLS, 30);
        t.addResource(Resource.WEAPONS, 4);
        t.setInfrastructureLevel(2);
        t.setAutoExpeditions(true);

        Expedition e = null;
        Coordinate quarry = null;
        int stone_bought = 0;
        for (int w = 0; w < 8 * Sim.WEEKS_PER_YEAR; w++)
        {
            tm.update();
            for (Expedition x : tm.getExpeditions()) if (x.getHome() == home) e = x;
            if (e != null && e.getFounded() != null) quarry = e.getFounded();
            Map<Resource, Integer> sold = tm.getTrade().getYearSold().get(quarry + ">" + home);
            if (quarry != null && sold != null) stone_bought = Math.max(stone_bought, sold.getOrDefault(Resource.STONE, 0));
            if (stone_bought > 0) break;
        }
        assertNotNull("an expedition was sent", e);
        assertEquals(Resource.STONE, e.getGoal());
        assertNotNull("it founded a settlement", quarry);
        Tile q = tm.getTile(quarry);
        assertEquals(Tile.TileType.HILLS, q.getTileType());
        assertEquals(Occupation.MINER, q.getSpecialty());
        assertTrue(quarry.distance(home) <= Trade.TRADE_RANGE);
        assertTrue("the quarry sold stone to the village", stone_bought > 0);
        assertTrue("the village kept its level", t.getInfrastructureLevel() == 2);
    }

    @Test
    public void test_partnerOnHillsStartsMiningInsteadOfAnExpedition()
    {
        // Seen in a run: a village ran out of stone, but the only hills in
        //  reach already held its lumber camp, so no new site was free and
        //  nothing happened. Now the camp is asked to mine stone and sells it.
        TileManager tm = map(40, 15, 20);
        Coordinate home = settle(tm, 8, 7, Occupation.FARMER, 70, 60);
        Tile t = tm.getTile(home);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 20);
        t.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 30);
        t.addResource(Resource.BREAD, 130 * WEEK * 30);
        t.addResource(Resource.LOGS, 200);
        t.setInfrastructureLevel(2);
        t.setAutoExpeditions(true);
        // The lumber camp on the hills, 12 tiles east
        Coordinate camp = settle(tm, 20, 7, Occupation.LUMBERJACK, 4, 20);
        Tile ct = tm.getTile(camp);
        ct.getPopulation().pushCreature(new Creature(Creature.Race.HUMAN, Occupation.HUNTER), 6);
        ct.addResource(Resource.TOOLS, 10);
        ct.setSpecialty(Occupation.LUMBERJACK);

        int stone_bought = 0;
        for (int w = 0; w < 4 * Sim.WEEKS_PER_YEAR && stone_bought == 0; w++)
        {
            tm.update();
            Map<Resource, Integer> sold = tm.getTrade().getYearSold().get(camp + ">" + home);
            if (sold != null) stone_bought = sold.getOrDefault(Resource.STONE, 0);
        }
        assertTrue("the camp mines stone", ct.getTradeJobs().contains(Occupation.MINER));
        assertTrue("and sells it to the village", stone_bought > 0);
        assertEquals("no expedition was needed", 0, tm.getExpeditions().size());
        assertEquals(2, t.getInfrastructureLevel());
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(TradeTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
