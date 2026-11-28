import java.util.*;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import org.junit.Before;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

public class CreatureTest
{
    @Before
    public void setUp()
    {
        Sim.setSeed(Sim.DEFAULT_SEED);
    }

    @Test
    public void test_newCreatureHasNoWealth()
    {
        Creature creature = new Creature(Creature.Race.HUMAN);
        assertEquals(0.0, creature.getWealth(), 0.0);
    }

    @Test
    public void test_yearOfIncome()
    {
        // LUMBERJACK earns 30/yr, spends 5/6 of it, and pays 10% tax
        // => keeps 30 - 25 - 3 = 2 per year
        Creature creature = new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK);
        for (int i = 0; i < Sim.WEEKS_PER_YEAR; i++)
        {
            creature.update(0.1, 1, 1);
        }
        assertEquals(2.0, creature.getWealth(), 0.0001);
        assertEquals(3.0 / Sim.WEEKS_PER_YEAR, creature.getTax(), 0.0001);
    }

    @Test
    public void test_updateLeavesNumbersToDemographics()
    {
        // A creature profile's update is income and tax only; births and
        //  deaths are handled by Demographics (see DemographicsTest)
        Creature creature = new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK);
        int n = 10000;
        for (int i = 0; i < Sim.WEEKS_PER_YEAR; i++)
        {
            n = creature.update(0.1, n, 1);
        }
        assertEquals(10000, n);
    }

    public static void main(String[] args)
    {
        Result result = JUnitCore.runClasses(CreatureTest.class);
        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}
