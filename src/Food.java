import java.util.*;

// What people eat, and how food spoils.
//
// FOOD is BREAD (baked by MILLERs from WHEAT) or MEAT (caught by HUNTERs).
// One unit feeds one creature for one day, so each creature eats 7 a week
// (Population.BREAD_PER_WEEK). MEAT is eaten first because it spoils fastest.
//
// Food spoils: each week a share of what's left in a stockpile goes bad
// (SPOILAGE_PER_WEEK). WHEAT spoils too, slowly; grain keeps well.
public class Food
{
  // Foods in the order they're eaten
  public static final List<Resource> FOODS =
    Collections.unmodifiableList(Arrays.asList(Resource.MEAT, Resource.BREAD));

  // Share of a stockpile lost each week
  public static final Map<Resource, Double> SPOILAGE_PER_WEEK = new EnumMap<Resource, Double>(Resource.class)
    {{
      // Fresh meat: about half is gone in 3 weeks
      put(Resource.MEAT, 0.20);
      // Bread (and the like): about half is gone in 23 weeks
      put(Resource.BREAD, 0.03);
      // Grain keeps: about half is gone in 69 weeks
      put(Resource.WHEAT, 0.01);
    }};

  public static boolean isFood(Resource r)
  {
    return FOODS.contains(r);
  }

  // How much of 'quantity' of 'r' spoils this week (random rounding)
  public static int spoiled(Resource r, int quantity)
  {
    Double rate = SPOILAGE_PER_WEEK.get(r);
    if (rate == null || quantity <= 0) return 0;
    return Math.min(quantity, Sim.roundStochastic(quantity * rate));
  }

  // Food a stockpile of 'r' needs to start with to feed 'per_week' for
  //  'weeks' weeks, given that what's left spoils each week:
  //  per_week * (1 + 1/(1-s) + 1/(1-s)^2 + ...) for 'weeks' terms
  public static int provisions(Resource r, int per_week, int weeks)
  {
    double s = SPOILAGE_PER_WEEK.getOrDefault(r, 0.0);
    double total = 0.0;
    for (int k = 0; k < weeks; k++)
    {
      total += per_week / Math.pow(1.0 - s, k);
    }
    return (int)Math.ceil(total);
  }

  // Food of all kinds in a stockpile
  public static int total(Tile t)
  {
    int n = 0;
    for (Resource r : FOODS) n += t.getResourceQuantity(r);
    return n;
  }

  // Eat up to 'needed' food from Tile 't', MEAT first. Returns how much was eaten.
  public static int eat(Tile t, int needed)
  {
    int eaten = 0;
    for (Resource r : FOODS)
    {
      if (eaten >= needed) break;
      eaten += t.extractResource(r, needed - eaten);
    }
    return eaten;
  }

  // A week of spoilage for everything in Tile 't'
  public static void spoil(Tile t)
  {
    for (Resource r : SPOILAGE_PER_WEEK.keySet())
    {
      int lost = spoiled(r, t.getResourceQuantity(r));
      if (lost > 0) t.extractResource(r, lost);
    }
  }
}
