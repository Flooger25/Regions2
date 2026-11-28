import java.util.*;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;
import org.junit.Before;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

// Ages, sexes, births, deaths, growing up, and families
public class DemographicsTest
{
    private static final int WEEK = Population.BREAD_PER_WEEK;

    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        Sim.reset();
    }

    // Adults in the occupation profiles and in the age records must match
    private static void assertInStep(Population p)
    {
        assertEquals("profiles vs ages", p.getAdultCount(), p.getDemographics().adultCount());
    }

    // 'n' children of 'job' all aged 'age', half boys and half girls
    private static Map<Occupation, int[][]> kids(Occupation job, int age, int n)
    {
        int[][] cells = new int[2][Demographics.ADULT_AGE];
        cells[Demographics.MALE][age] = n - n / 2;
        cells[Demographics.FEMALE][age] = n / 2;
        Map<Occupation, int[][]> out = new EnumMap<Occupation, int[][]>(Occupation.class);
        out.put(job, cells);
        return out;
    }

    @Test
    public void test_newAdultsAreHalfMenHalfWomen()
    {
        Population p = new Population();
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 100);
        Demographics d = p.getDemographics();
        assertEquals(100, d.adultCount());
        assertEquals(50, d.count(Demographics.MALE, 0, 99));
        assertEquals(50, d.count(Demographics.FEMALE, 0, 99));
        assertEquals(0, d.count(Demographics.MALE, 0, Demographics.ADULT_AGE - 1));
        assertEquals(0, p.getChildCount());
        assertEquals(100, p.getPopulation());
    }

    @Test
    public void test_agesStayInStepThroughEverything()
    {
        Population p = new Population();
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 60);
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 40);
        p.getDemographics().addChildren(kids(Occupation.FARMER, 5, 20));
        assertInStep(p);
        p.pullCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 10);
        assertInStep(p);
        Population other = new Population();
        assertEquals(15, p.transferOccupation(other, Occupation.FARMER, 15));
        assertEquals(5, p.transferChildren(other, 5));
        assertInStep(p);
        assertInStep(other);
        assertEquals(20, other.getPopulation());
        p.starve(50 * WEEK);
        assertInStep(p);
        p.killEach(0.2);
        assertInStep(p);
        p.modifyOccupation(Occupation.FARMER, Occupation.MILLER, 5);
        assertInStep(p);
        Population joined = new Population();
        joined.absorbPopulation(p);
        joined.absorbPopulation(other);
        assertInStep(joined);
        assertEquals(p.getPopulation() + other.getPopulation(), joined.getPopulation());
    }

    @Test
    public void test_childrenGrowUpIntoTheirParentsWork()
    {
        Demographics d = new Demographics();
        d.addChildren(kids(Occupation.FARMER, Demographics.ADULT_AGE - 1, 20));
        Map<Occupation, Integer> grown = new EnumMap<Occupation, Integer>(Occupation.class);
        int adult_deaths = 0;
        for (int w = 0; w < Sim.WEEKS_PER_YEAR; w++)
        {
            adult_deaths += d.step(0, new EnumMap<Occupation, Integer>(Occupation.class), grown);
        }
        int[] counts = d.drainCounts();
        // Everyone who didn't die turned 14 and became an adult farmer
        assertEquals(0, d.childCount());
        assertEquals(20 - counts[1], (int)grown.getOrDefault(Occupation.FARMER, 0));
        assertEquals(grown.get(Occupation.FARMER).intValue(), d.adultCount() + adult_deaths);
        assertEquals(counts[2], (int)grown.get(Occupation.FARMER));
    }

    @Test
    public void test_skilledTradesStartAsApprentices()
    {
        // Millers' children grow up as laborers, then train as millers;
        //  laborers' children are laborers straight away
        Tile t = new Tile(Tile.TileType.GRASSLAND);
        Population p = t.getPopulation();
        p.getDemographics().addChildren(kids(Occupation.MILLER, Demographics.ADULT_AGE - 1, 30));
        p.getDemographics().addChildren(kids(Occupation.LABORER, Demographics.ADULT_AGE - 1, 10));
        t.addResource(Resource.BREAD, 100000);
        for (int w = 0; w < Sim.WEEKS_PER_YEAR; w++) t.update();
        // At the end of the year they came of age
        assertEquals(0, p.getChildCount());
        boolean apprentices = false;
        for (Training.Batch b : t.getTraining())
        {
            if (b.owner.equals("Apprenticeship") && b.goal == Occupation.MILLER) apprentices = true;
        }
        assertTrue("apprenticeship started", apprentices);
        // Training as a miller takes a week; no materials needed
        t.drainEvents();
        for (int w = 0; w < Training.costOf(Occupation.MILLER).weeks + 1; w++) t.update();
        boolean trained = false;
        for (String event : t.drainEvents())
        {
            if (event.startsWith("Apprenticeship:") && event.endsWith("trained as MILLER"))
            {
                int n = Integer.parseInt(event.split(" ")[1]);
                assertTrue("apprentices " + n, n >= 25);
                trained = true;
            }
        }
        assertTrue(trained);
        assertInStep(p);
    }

    @Test
    public void test_birthsNeedCouples()
    {
        Demographics men_only = new Demographics();
        int[][] cells = new int[2][Demographics.MAX_AGE + 1];
        cells[Demographics.MALE][25] = 200;
        men_only.addAdults(cells);
        Map<Occupation, Integer> jobs = new EnumMap<Occupation, Integer>(Occupation.class);
        jobs.put(Occupation.FARMER, 200);
        for (int w = 0; w < Sim.WEEKS_PER_YEAR; w++)
        {
            men_only.step(0, jobs, new EnumMap<Occupation, Integer>(Occupation.class));
        }
        assertEquals(0, men_only.drainCounts()[0]);

        // 200 couples aged 25 have about FERTILITY * 200 children in a year
        Demographics couples = new Demographics();
        int[][] both = new int[2][Demographics.MAX_AGE + 1];
        both[Demographics.MALE][25] = 200;
        both[Demographics.FEMALE][25] = 200;
        couples.addAdults(both);
        jobs.put(Occupation.FARMER, 400);
        for (int w = 0; w < Sim.WEEKS_PER_YEAR; w++)
        {
            couples.step(0, jobs, new EnumMap<Occupation, Integer>(Occupation.class));
        }
        int births = couples.drainCounts()[0];
        double expected = 200 * Demographics.FERTILITY;
        assertTrue("births " + births, births > expected * 0.6 && births < expected * 1.4);
        // Newborns follow their parents' work (all farmers here)
        assertEquals(Collections.singleton(Occupation.FARMER), couples.childrenByFutureOccupation().keySet());
        assertTrue(couples.childCount() > 0 && couples.childCount() <= births);
    }

    @Test
    public void test_deathRatesByAge()
    {
        // 10,000 people aged 55 lose about DEATH_RATE (10%) in a year
        Demographics d = new Demographics();
        int[][] cells = new int[2][Demographics.MAX_AGE + 1];
        cells[Demographics.MALE][55] = 5000;
        cells[Demographics.FEMALE][55] = 5000;
        d.addAdults(cells);
        for (int w = 0; w < Sim.WEEKS_PER_YEAR - 1; w++)
        {
            d.step(0, new EnumMap<Occupation, Integer>(Occupation.class), new EnumMap<Occupation, Integer>(Occupation.class));
        }
        double died = (10000 - d.adultCount()) / 10000.0;
        assertEquals(Demographics.deathRate(55), died, 0.015);
        // Young adults die far less
        assertTrue(Demographics.deathRate(20) < Demographics.deathRate(55));
    }

    @Test
    public void test_starvationAndDangerTakeChildrenToo()
    {
        Population p = new Population();
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 50);
        p.getDemographics().addChildren(kids(Occupation.PEASANT, 6, 50));
        // Food for half of them
        assertEquals(50, p.starve(50 * WEEK));
        assertEquals(25, p.getAdultCount());
        assertEquals(25, p.getChildCount());
        assertInStep(p);
        // Travel hazards apply to children as well
        int before = p.getChildCount();
        Expedition.rollDeaths(p, 0.5);
        assertTrue(p.getChildCount() < before);
        assertInStep(p);
    }

    @Test
    public void test_expeditionsBringFamilies()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        TileManager tm = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png");
        Coordinate home = tm.getStartingSettlements().get(0);
        Population pop = tm.getTile(home).getPopulation();
        int expected_children = (int)Math.round(14.0 * pop.getChildCount() / pop.getAdultCount());
        assertTrue(expected_children > 0);
        Project p = tm.orderExpedition(home, 2, 4, 14, 12, true);
        assertEquals(expected_children, p.children);
        // Their food is packed too, with extra for what spoils on the road
        assertEquals(Food.provisions(Resource.BREAD, (20 + expected_children) * WEEK, 12),
                     (int)p.getKit().get(Resource.BREAD));
        for (int i = 0; i < 40 && p.getExpedition() == null; i++) tm.update();
        Expedition e = p.getExpedition();
        assertNotNull(e);
        assertTrue(e.getMembers().getChildCount() > 0);
        for (int i = 0; i < 60 && e.isActive(); i++) tm.update();
        assertEquals(Expedition.Status.SETTLED, e.getStatus());
        // The new village has children
        assertTrue(tm.getTile(e.getFounded()).getPopulation().getChildCount() > 0);
        assertInStep(tm.getTile(e.getFounded()).getPopulation());
        assertInStep(pop);
    }

    @Test
    public void test_villageLivesTenYearsWithoutStarving()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
        TileManager tm = new TileManager(50, 25, "bin/maps/ismaia_base_50x25.png");
        Coordinate home = tm.getStartingSettlements().get(0);
        Tile t = tm.getTile(home);
        int start = t.getPopulation().getPopulation();
        int starved = 0;
        for (int w = 0; w < 10 * Sim.WEEKS_PER_YEAR; w++)
        {
            tm.update();
            starved += t.getStarvedLastTick();
        }
        assertEquals(0, starved);
        int end = t.getPopulation().getPopulation();
        assertTrue("from " + start + " to " + end, end > start * 0.8 && end < start * 1.6);
        assertInStep(t.getPopulation());
    }

    // A starting-style village: 44 farmers, 14 millers, 52 laborers
    private static Population village()
    {
        Population p = new Population();
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 44);
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 14);
        p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 52);
        return p;
    }

    @Test
    public void test_groupsMovingOutAreFamilies()
    {
        // Seen in runs: hamlets founded with 1 man and 10 women (or the
        //  reverse) never grew. People moving out now come as families:
        //  men and women within one of each other.
        for (int trial = 0; trial < 5; trial++)
        {
            Population home = village();
            Population group = new Population();
            home.transferOccupation(group, Occupation.FARMER, 4);
            home.transferOccupation(group, Occupation.MILLER, 2);
            home.transferOccupation(group, Occupation.LABORER, 5);
            Demographics d = group.getDemographics();
            int men = d.count(Demographics.MALE, Demographics.ADULT_AGE, Demographics.MAX_AGE);
            int women = d.count(Demographics.FEMALE, Demographics.ADULT_AGE, Demographics.MAX_AGE);
            assertEquals(11, men + women);
            assertTrue(men + " men, " + women + " women", Math.abs(men - women) <= 1);
            assertInStep(home);
            assertInStep(group);
        }
    }

    @Test
    public void test_whoLeavesIsRandomNotAlwaysTheSamePeople()
    {
        // Small groups used to be split off by rounding, which always took
        //  the same ages: every group was identical. Now they vary.
        Set<String> groups = new HashSet<String>();
        for (int trial = 0; trial < 10; trial++)
        {
            Population home = village();
            Population group = new Population();
            home.transferOccupation(group, Occupation.LABORER, 6);
            Demographics d = group.getDemographics();
            StringBuilder ages = new StringBuilder();
            for (int a = Demographics.ADULT_AGE; a <= Demographics.MAX_AGE; a++)
            {
                ages.append(d.count(Demographics.MALE, a, a)).append(d.count(Demographics.FEMALE, a, a));
            }
            groups.add(ages.toString());
        }
        assertTrue("distinct groups: " + groups.size(), groups.size() > 5);
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(DemographicsTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
