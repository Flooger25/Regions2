import java.util.*;

public class Economy implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

    // Map of base cost for a given resource. This is constantly updated
    // as the demand and supply of cost of labor changes.
    //
    // Rule 1: Cost of Labor >= Cost of Living
    // Rule 2: Cost of Living = Cost of Food * Food N + Cost of Housing + Lifestyle
    // Rule 3: Cost of Resource = Cost of Labor + Cost of Materials
    public Map<Resource, Double> base_costs;
    // Track the current iteration in which a resource was updated. This is
    // incremented every time a resource's base cost is calculated. Used to
    // make sure resources are all updated in unison.
    public Map<Resource, Integer> iteration;

    public Economy()
    {
        this.base_costs = new Hashtable<Resource, Double>();
        base_costs.put(Resource.BREAD, 1.0);
    }

    public void printBaseCosts()
    {
        System.out.println(base_costs + "\n");
    }

    public void setBaseCostOfResource(Resource r, Double cost)
    {
        // Set base cost
        base_costs.put(r, cost);
        // Update remaining resources
        for (Resource res : Resource.values())
        {
            if (res != r) calcBaseCostOfResource(res);
        }
    }

    public Double getBaseCostOfResource(Resource r)
    {
        if (base_costs.get(r) != null)
        {
            return base_costs.get(r);
        }
        return calcBaseCostOfResource(r);
    }

    public Double calcBaseCostOfResource(Resource r)
    {
        // if (base_costs.get(r) != null && OccupationManager.recipe_rates.get(r) != null)
        // {
        //     return base_costs.get(r);
        // }
        // R gen * R cost = C living + SUM ( Number of Needed R * Needed R Cost)
        Double cost = 0.0;
        Map<Resource, Double> needed = Tile.recipes.get(r);
        // This is not a primary resource
        if (needed != null)
        {
            Double materials_cost = 0.0;
            for (Map.Entry<Resource, Double> entry : needed.entrySet())
            {
                // For Logs => Lumber
                // 1500 * 1/15 + LOG Cost = 100 LOG Cost <= need 100 Logs to make 1500 lumber, so we use that
                materials_cost += OccupationManager.recipe_rates.get(r) * entry.getValue() * getBaseCostOfResource(entry.getKey());
            }
            // TODO - Use cost of labor
            cost = (calcBaseCostOfLiving() + materials_cost) / OccupationManager.recipe_rates.get(r);
        }
        // This is a primary resource
        else
        {
            int base_harvest_rate = OccupationManager.getBaseHarvestRate(r);
            if (base_harvest_rate == 0)
            {
                return 0.0;
            }
            // TODO - Use cost of labor
            cost = calcBaseCostOfLiving() / base_harvest_rate;
        }
        base_costs.put(r, cost);
        return base_costs.get(r);
    }

    // TODO
    public Double calcCostOfLabor()
    {
        // TODO
        return 0.0;
    }

    public Double calcBaseCostOfLiving()
    {
        return getBaseCostOfResource(Resource.BREAD) * 3 * 365 + 10.0 + 1.0;
    }

    public Double calcBaseCostOfLiving(Occupation o)
    {
        if (Creature.occupation_income.get(o) != null)
        {
            return base_costs.get(Resource.BREAD) * 100 + Double.valueOf(Creature.occupation_income.get(o));
            // return Double.valueOf(Creature.occupation_income.get(o));
        }
        return 0.0;
    }
}
