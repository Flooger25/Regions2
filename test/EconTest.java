import java.util.*;
import java.lang.Math;

// JUnit testing infrastructure
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.After;
import org.junit.Before;
import org.junit.runner.notification.Failure;

public class EconTest
{
    private Economy eco;

    @Before
    public void setUp()
    {
        eco = new Economy();
    }

    @After
    public void tearDown()
    {
        // TODO
        // pop.wipeOutEconomy();
    }

    @Test
    public void test_base_cost()
    {
        // SETUP
        // pop.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK), 10);
        // pop.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.NOBLE), 3);
        // pop.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.WOODCRAFTER), 7);
        // pop.printEconomy();
        // TEST
        assertEquals(0.8848, eco.calcBaseCostOfResource(Resource.LUMBER), 0.0001);
        assertEquals(2.212, eco.calcBaseCostOfResource(Resource.LOGS), 0.001);
        // assertEquals(1.0, eco.calcBaseCostOfResource(Resource.BREAD), 0.1);
        assertEquals(0.0026544, eco.calcBaseCostOfResource(Resource.CHARCOAL), 0.000001);
        assertEquals(436.35386, eco.calcBaseCostOfResource(Resource.ARMOR), 0.00001);
        eco.calcBaseCostOfResource(Resource.METAL);
        eco.calcBaseCostOfResource(Resource.CP);
        eco.calcBaseCostOfResource(Resource.GEMS);
        eco.calcBaseCostOfResource(Resource.STONE);
        eco.calcBaseCostOfResource(Resource.LIVESTOCK);
        eco.calcBaseCostOfResource(Resource.FIBERS);
        eco.calcBaseCostOfResource(Resource.BRICK);
        eco.calcBaseCostOfResource(Resource.WEAPONS);
        eco.calcBaseCostOfResource(Resource.WHEAT);

        eco.printBaseCosts();

        // eco.setBaseCostOfResource(Resource.WHEAT, 0.5);
        eco.printBaseCosts();
        eco.calcBaseCostOfResource(Resource.BREAD);
        eco.calcBaseCostOfResource(Resource.ARMOR);
        eco.calcBaseCostOfResource(Resource.BRICK);
        eco.calcBaseCostOfResource(Resource.LUMBER);
        eco.printBaseCosts();
        
        eco.setBaseCostOfResource(Resource.WHEAT, 3.0);
        eco.calcBaseCostOfResource(Resource.BREAD);
        eco.calcBaseCostOfResource(Resource.ARMOR);
        eco.calcBaseCostOfResource(Resource.BRICK);
        eco.calcBaseCostOfResource(Resource.LUMBER);
        eco.printBaseCosts();

        eco.calcBaseCostOfResource(Resource.BREAD);
        eco.calcBaseCostOfResource(Resource.BREAD);
        eco.calcBaseCostOfResource(Resource.BREAD);
        eco.calcBaseCostOfResource(Resource.BREAD);
        for (int i=0; i < 100000; i++)
        {
            eco.calcBaseCostOfResource(Resource.BREAD);
        }
        eco.printBaseCosts();
    }

    public static void main(String[] args)
    {
        JUnitCore JUC = new JUnitCore();
        Result result = JUC.runClasses(EconTest.class);

        for (Failure failure : result.getFailures())
        {
            System.out.println(failure.toString());
        }
        System.out.println(result.wasSuccessful());
    }
}