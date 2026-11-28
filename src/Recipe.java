import java.util.*;

// One way of making a Resource: what goes in, who makes it, and how fast.
//
// A product can have several recipes (e.g. stone or iron TOOLS). The planner
// (Project) picks whichever it can actually make; when nobody has ordered
// anything, a maker spends its time on its 'default' recipe (MILLERs bake
// BREAD, WOODCRAFTERs cut LUMBER, ...).
//
// ALL recipes live in ALL below. The older lookup tables (Tile.recipes,
// OccupationManager.recipe_rates, OccupationManager.process_policy) are
// built from this list.
public class Recipe implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  // Loading a saved world: use the one recipe of this name from ALL, so
  //  saved production orders match the recipes the code uses
  private Object readResolve()
  {
    for (Recipe r : ALL)
    {
      if (r.name.equals(name) && r.product == product) return r;
    }
    return this;
  }

  public final String name;
  public final Resource product;
  // Amount of each input needed per ONE product. Fractions are allowed:
  //  1/15 LOGS per LUMBER means one log makes 15 lumber.
  public final Map<Resource, Double> inputs;
  public final Occupation maker;
  // Products one maker makes per year at infrastructure 0
  public final int rate_per_year;
  // Profession level needed to use the recipe.
  // TODO - Everything is level 1 for now; higher levels will unlock harder
  //  recipes.
  public final int level;
  // Made when the maker has nothing else ordered
  public final boolean is_default;

  private Recipe(String name, Resource product, Occupation maker, int rate_per_year, boolean is_default,
                 Object... inputs)
  {
    this.name = name;
    this.product = product;
    this.maker = maker;
    this.rate_per_year = rate_per_year;
    this.level = 1;
    this.is_default = is_default;
    Map<Resource, Double> in = new EnumMap<Resource, Double>(Resource.class);
    for (int i = 0; i < inputs.length; i += 2)
    {
      in.put((Resource)inputs[i], ((Number)inputs[i + 1]).doubleValue());
    }
    this.inputs = Collections.unmodifiableMap(in);
  }

  // Every recipe. For each product, the first one listed is its "primary"
  //  recipe (used by the older tables and the Economy).
  public static final List<Recipe> ALL = Collections.unmodifiableList(Arrays.asList(
    // SECONDARY MATERIALS
    new Recipe("Lumber", Resource.LUMBER, Occupation.WOODCRAFTER, 1500, true,
               Resource.LOGS, 1.0 / 15.0),
    new Recipe("Charcoal", Resource.CHARCOAL, Occupation.CHARCOALER, 500000, true,
               Resource.LOGS, 1.0 / 5000.0),
    new Recipe("Bricks", Resource.BRICK, Occupation.MASON, 1000, true,
               Resource.STONE, 1.0 / 2.0),
    // COMPLETED PRODUCTS
    new Recipe("Bread", Resource.BREAD, Occupation.MILLER, 2000, true,
               Resource.WHEAT, 1.0),
    new Recipe("Metal weapons", Resource.WEAPONS, Occupation.WEAPONCRAFTER, 100, true,
               Resource.FIBERS, 10.0, Resource.METAL, 3.0, Resource.CHARCOAL, 50.0),
    new Recipe("Spears", Resource.WEAPONS, Occupation.WOODCRAFTER, 520, false,
               Resource.LUMBER, 2.0, Resource.FIBERS, 1.0),
    new Recipe("Armor", Resource.ARMOR, Occupation.ARMORER, 20, true,
               Resource.FIBERS, 50.0, Resource.METAL, 100.0, Resource.CHARCOAL, 500.0),
    new Recipe("Stone tools", Resource.TOOLS, Occupation.WOODCRAFTER, 260, false,
               Resource.LUMBER, 2.0, Resource.STONE, 1.0),
    new Recipe("Iron tools", Resource.TOOLS, Occupation.WEAPONCRAFTER, 260, false,
               Resource.LUMBER, 1.0, Resource.METAL, 1.0, Resource.CHARCOAL, 2.0)
  ));

  // All recipes that make 'r', in listed order
  public static List<Recipe> forProduct(Resource r)
  {
    List<Recipe> out = new ArrayList<Recipe>();
    for (Recipe recipe : ALL)
    {
      if (recipe.product == r) out.add(recipe);
    }
    return out;
  }

  // The first recipe listed for 'r', or null if 'r' is a raw resource
  public static Recipe primaryFor(Resource r)
  {
    for (Recipe recipe : ALL)
    {
      if (recipe.product == r) return recipe;
    }
    return null;
  }

  // All recipes Occupation 'o' can make
  public static List<Recipe> byMaker(Occupation o)
  {
    List<Recipe> out = new ArrayList<Recipe>();
    for (Recipe recipe : ALL)
    {
      if (recipe.maker == o) out.add(recipe);
    }
    return out;
  }

  // What Occupation 'o' makes when nothing is ordered, or null
  public static Recipe defaultFor(Occupation o)
  {
    for (Recipe recipe : ALL)
    {
      if (recipe.maker == o && recipe.is_default) return recipe;
    }
    return null;
  }

  // Whether 'r' is made by a recipe (as opposed to harvested or gathered)
  public static boolean isCrafted(Resource r)
  {
    return primaryFor(r) != null;
  }

  // Products one maker makes in one tick at infrastructure 'I'
  public double ratePerTick(int I)
  {
    return Sim.perTick(rate_per_year) * OccupationManager.productionFactor(I);
  }

  // Products made per "batch". Fractional inputs can't be split, so e.g.
  //  LUMBER (1/15 LOGS each) is made 15 at a time from one whole log.
  public int batchSize()
  {
    int batch = 1;
    for (double amount : inputs.values())
    {
      if (amount < 1.0)
      {
        batch = lcm(batch, (int)Math.round(1.0 / amount));
      }
    }
    return batch;
  }

  // Raw resource units that go into one product, following crafted inputs
  //  down to their raw materials. Used to pick the cheapest recipe.
  public double rawCostPerProduct()
  {
    double total = 0.0;
    for (Map.Entry<Resource, Double> in : inputs.entrySet())
    {
      Recipe sub = primaryFor(in.getKey());
      total += in.getValue() * (sub == null ? 1.0 : sub.rawCostPerProduct());
    }
    return total;
  }

  private static int gcd(int a, int b)
  {
    while (b > 0)
    {
      int t = b;
      b = a % b;
      a = t;
    }
    return a;
  }

  private static int lcm(int a, int b)
  {
    return a * (b / gcd(a, b));
  }

  public String toString()
  {
    StringBuilder sb = new StringBuilder(name + " (" + maker + "): ");
    boolean first = true;
    for (Map.Entry<Resource, Double> in : inputs.entrySet())
    {
      if (!first) sb.append(" + ");
      first = false;
      double v = in.getValue();
      sb.append(v >= 1.0 ? String.format("%.0f", v) : String.format("1/%.0f", 1.0 / v)).append(' ').append(in.getKey());
    }
    return sb.append(" -> 1 ").append(product).toString();
  }
}
