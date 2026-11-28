import java.util.*;
import java.lang.Math;

enum Occupation
{
  // Poor
  HIRELING, PEASANT, LABORER,
  // Harvesters
  LUMBERJACK, MINER, FARMER,
  // Secondary Materials
  CHARCOALER,
  // Primary Products
  ARMORER, MASON, MILLER, WEAPONCRAFTER, WOODCRAFTER,
  // Services
  CLERIC, PRIEST, MERCHANT, LAW_ENFORCEMENT, ADVENTURER,
  // Expeditions: SCOUTs (rangers) survey land, GUARDs fight
  // TODO - SOLDIER, MERCENARY
  SCOUT, GUARD,
  // Food from the wild: catches MEAT (see TileManager.hunt)
  HUNTER,
  // Prestige
  NOBLE, POLITICIAN,
}

public class OccupationManager
{
  // NOTE - Every rate in this file is an ANNUAL figure for one worker at
  //  infrastructure 0. Use the helpers below (performHarvest,
  //  getRecipeRatePerTick) to get the amount for a single tick (one week).

  // Super table of base harvest rates before other factors
  // NOTE - Only PRIMARY resources belong here. Anything with a recipe in
  //  Tile.recipes (e.g. LUMBER) is crafted by its Occupation instead.
  public static final Map<Occupation, Map<Resource, Integer>>
    base_harvest_rates = new Hashtable<Occupation, Map<Resource, Integer>>()
    {{
      put(Occupation.LUMBERJACK, new Hashtable<Resource, Integer>()
      {{
        put(Resource.LOGS, 500);
      }});
      put(Occupation.MINER, new Hashtable<Resource, Integer>()
      {{
        put(Resource.METAL, 300);
        put(Resource.CP, 150);
        put(Resource.GEMS, 10);
        put(Resource.STONE, 1000);
      }});
      put(Occupation.FARMER, new Hashtable<Resource, Integer>()
      {{
        // Farming takes a lot of hands: 20 FARMERs feed about 40 people at
        //  infrastructure 0. One FARMER feeds 2 people, who eat
        //  2 * 7 BREAD * 52 weeks = 728 WHEAT a year. A farmer spends 75%
        //  of their time on WHEAT (harvest_policy), so 728 / 0.75 = ~970.
        // NOTE - Infrastructure multiplies this (x2 at level 1).
        put(Resource.WHEAT, 970);
        // put(Resource.LIVESTOCK, 1);
        put(Resource.FIBERS, 5000);
      }});
    }};
  
  // Table of base rates for creating different items. Essentially the maximum
  // amount of a resource that can be made by an individual of the trade.
  // NOTE - Built from each product's primary recipe in Recipe.ALL; edit
  //  that list, not this table.
  public static final Map<Resource, Integer>
    recipe_rates = new EnumMap<Resource, Integer>(Resource.class);
  
  // Percentage of how much output a laborer does in creating a resource
  // relative to their Occupation's counterpart.
  public static final Double LABORER_RATE = 0.2;

  // Multiplier on a worker's output from the Tile's infrastructure level.
  //  log2(I + 1) + 1 => I=0: 1x, I=1: 2x, I=3: 3x, I=7: 4x
  // NOTE - Infrastructure 0 still produces at the base rate, otherwise a
  //  brand-new settlement could never produce anything.
  public static double productionFactor(int I)
  {
    if (I < 0) I = 0;
    return (Math.log(I + 1) / Math.log(2)) + 1;
  }

  // How much of Resource 'r' a single worker can craft in one tick at
  //  infrastructure 'I'. Returns 0 if 'r' has no recipe rate.
  public static double getRecipeRatePerTick(Resource r, int I)
  {
    if (recipe_rates.get(r) == null)
    {
      return 0.0;
    }
    return Sim.perTick(recipe_rates.get(r)) * productionFactor(I);
  }

  // Table to track how each occupation's resource harvesting is
  //  allocated. Useful if a particular occupation can harvest more than
  //  one type of resource.
  // NOTE - The sum of the N doubles must be 1.0
  private Map<Occupation, Map<Resource, Double>>
    harvest_policy = new Hashtable<Occupation, Map<Resource, Double>>()
    {{
      put(Occupation.LUMBERJACK, new Hashtable<Resource, Double>()
      {{
        put(Resource.LOGS, 1.0);
      }});
      put(Occupation.MINER, new Hashtable<Resource, Double>()
      {{
        put(Resource.METAL, 0.25);
        put(Resource.CP, 0.0);
        put(Resource.GEMS, 0.0);
        put(Resource.STONE, 0.25);
      }});
      put(Occupation.FARMER, new Hashtable<Resource, Double>()
      {{
        put(Resource.WHEAT, 0.75);
        // put(Resource.LIVESTOCK, 0.0);
        put(Resource.FIBERS, 0.25);
      }});
    }};
  
  // Table to track which recipes are associated with which Occupation.
  //  This is useful to determine what to do with each non-primary
  //  resource.
  // NOTE - Built from Recipe.ALL; edit that list, not this table.
  public static final Map<Occupation, Map<Resource, Boolean>>
    process_policy = new EnumMap<Occupation, Map<Resource, Boolean>>(Occupation.class);

  static
  {
    for (Recipe recipe : Recipe.ALL)
    {
      if (!recipe_rates.containsKey(recipe.product))
      {
        recipe_rates.put(recipe.product, recipe.rate_per_year);
      }
      process_policy.computeIfAbsent(recipe.maker, k -> new EnumMap<Resource, Boolean>(Resource.class))
                    .put(recipe.product, true);
    }
  }
  
  // Which Occupations each Occupation can retrain into.
  // This mirrors the "Valid Occupation Conversions" grid in Statistics.xlsx
  //  (rows 37-55): each row is the Occupation converting FROM, and a green
  //  cell means it can become that column's Occupation.
  // NOTE - ADVENTURER, SCOUT and GUARD aren't in the sheet; their rows and
  //  the conversions into them (marked below) were added here.
  public static final Map<Occupation, List<Occupation>> can_become =
    new EnumMap<Occupation, List<Occupation>>(Occupation.class);

  // Default number of ticks (weeks) a conversion takes.
  // NOTE - The real cost of each conversion is Training.costOf(destination);
  //  the conversion policy below stores its weeks.
  public static final int DEFAULT_CONVERSION_TICKS = 1;

  // Table that tracks which occupations can be converted into the high-level
  // occupation, i.e. to get to some Occupation X, you need Occupations A, B, or C.
  // First Occupation - Occupation you would like to obtain/transfer to
  // Second Occupation - Occupation needed that can be converted to the first
  // Integer - Number of ticks/updates/cycles needed for the change to occur
  //   NOTE - A number of 0 implies an instantaneous transfer
  // NOTE - Built from 'can_become' below; edit that table, not this one.
  public static final Map<Occupation, Map<Occupation, Integer>>
    occupation_conversion_policy = new EnumMap<Occupation, Map<Occupation, Integer>>(Occupation.class);

  // Add a row of the conversion grid: 'from' can become each of 'to'
  private static void becomes(Occupation from, Occupation... to)
  {
    can_become.put(from, Collections.unmodifiableList(Arrays.asList(to)));
  }

  static
  {
    becomes(Occupation.HIRELING,
            Occupation.PEASANT, Occupation.LABORER, Occupation.LAW_ENFORCEMENT,
            Occupation.SCOUT, Occupation.GUARD);  // SCOUT, GUARD not in the sheet
    becomes(Occupation.PEASANT,
            Occupation.HIRELING, Occupation.LABORER);
    becomes(Occupation.LABORER,
            Occupation.HIRELING, Occupation.PEASANT, Occupation.FARMER,
            Occupation.HUNTER);  // HUNTER not in the sheet
    becomes(Occupation.LUMBERJACK,
            Occupation.HIRELING, Occupation.PEASANT, Occupation.LABORER, Occupation.MINER,
            Occupation.CHARCOALER, Occupation.WOODCRAFTER,
            Occupation.SCOUT);  // SCOUT not in the sheet
    becomes(Occupation.MINER,
            Occupation.HIRELING, Occupation.PEASANT, Occupation.LABORER, Occupation.LUMBERJACK,
            Occupation.FARMER, Occupation.CHARCOALER, Occupation.MASON);
    becomes(Occupation.FARMER,
            Occupation.HIRELING, Occupation.PEASANT, Occupation.LABORER, Occupation.LUMBERJACK,
            Occupation.MINER, Occupation.CHARCOALER, Occupation.MILLER,
            Occupation.HUNTER);  // HUNTER not in the sheet
    becomes(Occupation.CHARCOALER,
            Occupation.HIRELING, Occupation.PEASANT, Occupation.LABORER);
    becomes(Occupation.ARMORER,
            Occupation.MASON, Occupation.MILLER, Occupation.WEAPONCRAFTER, Occupation.WOODCRAFTER,
            Occupation.MERCHANT, Occupation.LAW_ENFORCEMENT);
    becomes(Occupation.MASON,
            Occupation.HIRELING, Occupation.PEASANT, Occupation.LABORER, Occupation.LUMBERJACK,
            Occupation.MINER, Occupation.FARMER, Occupation.MILLER, Occupation.WOODCRAFTER,
            Occupation.MERCHANT, Occupation.LAW_ENFORCEMENT);
    becomes(Occupation.MILLER,
            Occupation.HIRELING, Occupation.PEASANT, Occupation.LABORER, Occupation.LUMBERJACK,
            Occupation.MINER, Occupation.FARMER, Occupation.CHARCOALER, Occupation.WOODCRAFTER);
    becomes(Occupation.WEAPONCRAFTER,
            Occupation.FARMER, Occupation.ARMORER, Occupation.MASON, Occupation.MILLER,
            Occupation.WOODCRAFTER, Occupation.MERCHANT, Occupation.LAW_ENFORCEMENT);
    becomes(Occupation.WOODCRAFTER,
            Occupation.HIRELING, Occupation.PEASANT, Occupation.LABORER, Occupation.LUMBERJACK,
            Occupation.MINER, Occupation.FARMER, Occupation.CHARCOALER, Occupation.ARMORER,
            Occupation.MASON, Occupation.MILLER, Occupation.MERCHANT);
    becomes(Occupation.CLERIC,
            Occupation.HIRELING, Occupation.PEASANT, Occupation.LABORER, Occupation.FARMER,
            Occupation.CHARCOALER, Occupation.MILLER, Occupation.PRIEST);
    becomes(Occupation.PRIEST,
            Occupation.MERCHANT, Occupation.NOBLE, Occupation.POLITICIAN);
    becomes(Occupation.MERCHANT,
            Occupation.CLERIC, Occupation.PRIEST, Occupation.NOBLE, Occupation.POLITICIAN);
    becomes(Occupation.LAW_ENFORCEMENT,
            Occupation.HIRELING, Occupation.LABORER, Occupation.NOBLE,
            Occupation.GUARD);  // GUARD not in the sheet
    becomes(Occupation.NOBLE,
            Occupation.PRIEST, Occupation.MERCHANT, Occupation.LAW_ENFORCEMENT, Occupation.POLITICIAN);
    becomes(Occupation.POLITICIAN,
            Occupation.PRIEST, Occupation.MERCHANT, Occupation.NOBLE);
    // Not in the sheet
    becomes(Occupation.ADVENTURER,
            Occupation.LUMBERJACK, Occupation.MINER, Occupation.FARMER, Occupation.MILLER,
            Occupation.SCOUT, Occupation.GUARD, Occupation.HUNTER);
    becomes(Occupation.SCOUT,
            Occupation.HIRELING, Occupation.LABORER, Occupation.LUMBERJACK, Occupation.GUARD,
            Occupation.HUNTER);
    becomes(Occupation.GUARD,
            Occupation.HIRELING, Occupation.LABORER, Occupation.LAW_ENFORCEMENT, Occupation.SCOUT,
            Occupation.HUNTER);
    becomes(Occupation.HUNTER,
            Occupation.LABORER, Occupation.FARMER, Occupation.SCOUT, Occupation.GUARD);

    // Invert into the destination => sources table the rest of the code uses
    for (Map.Entry<Occupation, List<Occupation>> row : can_become.entrySet())
    {
      for (Occupation dest : row.getValue())
      {
        occupation_conversion_policy
          .computeIfAbsent(dest, k -> new EnumMap<Occupation, Integer>(Occupation.class))
          .put(row.getKey(), Training.costOf(dest).weeks);
      }
    }
  }

  private Occupation type;

  public OccupationManager() {}

  public static int getBaseHarvestRate(Resource r)
  {
    for (Map.Entry<Occupation, Map<Resource, Integer>> occupation_level : base_harvest_rates.entrySet())
    {
      for (Map.Entry<Resource, Integer> entry : occupation_level.getValue().entrySet())
      {
        if (entry.getKey() == r)
        {
          return entry.getValue();
        }
      }
    }
    return 0;
  }

  public Map<Occupation, Map<Resource, Double>> getHarvestPolicy()
  {
    return harvest_policy;
  }

  public Boolean updatePolicy(Occupation o, Resource r, Double rate)
  {
    if (harvest_policy.get(o) == null)
    {
      return false;
    }
    if (harvest_policy.get(o).get(r) == null)
    {
      return false;
    }
    harvest_policy.get(o).put(r, rate);
    return true;
  }

  // Find total weights in a policy
  // TODO - Check that the weights in a given occupation sum to 1.0
  public Double verifyPolicyWeight(Occupation o)
  {
    // Make sure the Occupation given is a harvest one
    if (harvest_policy.get(o) != null)
    {
      Double total = 0.0;
      Map<Resource, Double> weights = harvest_policy.get(o);
      // Iterate through weights and find total value
      for (Map.Entry<Resource, Double> entry : weights.entrySet())
      {
        total += entry.getValue();
      }
      return total;
    }
    return 0.0;
  }

  // How much a single worker of Occupation 'o' harvests in ONE TICK at
  //  infrastructure 'I'. Values are fractional; the caller multiplies by the
  //  number of workers and then rounds (see Sim.roundStochastic).
  public Map<Resource, Double> performHarvest(Occupation o, int I)
  {
    return performHarvest(o, I, null);
  }

  // Same as above, but only for the resources that exist on 'terrain' (see
  //  Tile.valid_resource_tiles). The worker spends all of their time on
  //  those, e.g. a FARMER in a FOREST harvests only FIBERS, at full rate.
  // A null 'terrain' harvests everything in the policy.
  public Map<Resource, Double> performHarvest(Occupation o, int I, Tile.TileType terrain)
  {
    if (harvest_policy.get(o) == null || base_harvest_rates.get(o) == null)
    {
      return null;
    }

    Map<Resource, Double> harvested = new EnumMap<Resource, Double>(Resource.class);
    Map<Resource, Integer> base_rates = base_harvest_rates.get(o);
    Map<Resource, Double> weights = harvest_policy.get(o);

    // Total weight of the resources that can actually be harvested here
    double total_weight = 0.0;
    for (Map.Entry<Resource, Double> entry : weights.entrySet())
    {
      if (isHarvestableOn(entry.getKey(), terrain))
      {
        total_weight += entry.getValue();
      }
    }
    if (total_weight <= 0.0)
    {
      return harvested;
    }

    for (Map.Entry<Resource, Double> entry : weights.entrySet())
    {
      Resource r = entry.getKey();
      if (!isHarvestableOn(r, terrain) || base_rates.get(r) == null)
      {
        continue;
      }
      // harvested = (base_rate / 52) * weight * (log2 (I + 1) + 1)
      double quantity = Sim.perTick(base_rates.get(r)) * entry.getValue() * productionFactor(I) / total_weight;
      harvested.put(r, quantity);
    }
    return harvested;
  }

  // Whether primary Resource 'r' exists on 'terrain'. A null terrain allows all.
  public static boolean isHarvestableOn(Resource r, Tile.TileType terrain)
  {
    if (terrain == null)
    {
      return true;
    }
    Map<Tile.TileType, Boolean> valid = Tile.valid_resource_tiles.get(r);
    return valid != null && valid.get(terrain) != null;
  }

  // Check if going from Occupation 'src' to Occupation 'dest'
  //  is a valid conversion
  public static Boolean isValidConversion(Occupation dest, Occupation src)
  {
    if (dest == null || src == null)
    {
      return false;
    }
    if (occupation_conversion_policy.get(dest) != null)
    {
      if (occupation_conversion_policy.get(dest).get(src) != null)
      {
        return true;
      }
    }
    return false;
  }

  // Just test stuff
  public static void main(String[] args)
  {
    int passes = 0;
    OccupationManager om = new OccupationManager();
    System.out.println("Ed : " + occupation_conversion_policy);
    if (om.isValidConversion(Occupation.LUMBERJACK, Occupation.WOODCRAFTER)) passes++;
    if (!om.isValidConversion(Occupation.HIRELING, Occupation.NOBLE)) passes++;
    if (!om.isValidConversion(Occupation.NOBLE, Occupation.PEASANT)) passes++;

    System.out.println("Ed : " + om.performHarvest(Occupation.LUMBERJACK, 1));
    System.out.println("Ed : " + om.performHarvest(Occupation.LUMBERJACK, 3));
    System.out.println("Ed : " + om.performHarvest(Occupation.LUMBERJACK, 8));
    System.out.println("Ed : " + om.performHarvest(Occupation.LUMBERJACK, 10));
    System.out.println(om.verifyPolicyWeight(Occupation.LUMBERJACK));

    System.out.println(om.updatePolicy(Occupation.LUMBERJACK, Resource.METAL, 100.0));
    System.out.println(om.verifyPolicyWeight(Occupation.LUMBERJACK));
    System.out.println(om.updatePolicy(Occupation.LUMBERJACK, Resource.LUMBER, 0.1));
    System.out.println(om.verifyPolicyWeight(Occupation.LUMBERJACK));
    System.out.println("Ed : " + om.performHarvest(Occupation.LUMBERJACK, 1));

    System.out.println("TESTS PASSED : [" + passes + "/3]");
  }
}
