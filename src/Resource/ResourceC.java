import java.util.*;

// Resource types
enum RES
{
  // Primary resources that are harvested
  LOGS, METAL, CP, GEMS, STONE, WHEAT, LIVESTOCK, FIBERS,
  // Secondary materials that were processed
  CHARCOAL, LUMBER, BRICK,
  // Completed products
  BREAD, ARMOR, WEAPONS,
}

public class ResourceC
{
    // Enum of which resource type this is
    protected RES type;
    protected Double weight;
    protected Double volume;
    // Whether this resource can be transported or not
    protected Boolean movable;
    // If this resource is harvestable or not, whether it be in
    // a mine or forest or on a farm
    protected Boolean harvestable;
    // If the harvestable is false, then we need a recipe to get
    // thee resource, which requires some amount of different
    // resources.
    protected Map<RES, Double> recipe;

    public ResourceC() {}

    public RES getResType()
    {
        return type;
    }

    public Map<RES, Double> getRecipe()
    {
        return recipe;
    }

    public Boolean isMovable()
    {
        return movable;
    }

    public Boolean isHarvestable()
    {
        return harvestable;
    }
}
