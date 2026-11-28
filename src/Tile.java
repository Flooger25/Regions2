import java.util.*;
import java.awt.Color;

// Resource types
enum Resource
{
  // Primary resources that are harvested
  LOGS, METAL, CP, GEMS, STONE, WHEAT, LIVESTOCK, FIBERS,
  // Secondary materials that were processed
  CHARCOAL, LUMBER, BRICK,
  // Completed products
  BREAD, ARMOR, WEAPONS, TOOLS,
  // Food caught by HUNTERs
  MEAT,
}

// Valid directions are N, S, E, W
//    [ ]
// [] [X] []
//    [ ]
//
// TODO - Add angular direction configuration
enum Direction
{
  N, S, E, W,
  NW, NE, SW, SE,
}

public class Tile implements java.io.Serializable, MarketPlace
{
  private static final long serialVersionUID = 1L;

  // Geographic tile type
  public enum TileType
  {
    FOREST, GRASSLAND, SEA, MOUNTAIN, HILLS
  }

  // Table of weights of environment on travel time.
  // Each double represents the number that is subtracted against the
  //  base time. The lower the number, the easier it is to travel
  //  through this tile.
  public static final Map<TileType, Double>
    env_travel_weight = new Hashtable<TileType, Double>()
    {{
      put(TileType.FOREST, 0.3);
      put(TileType.GRASSLAND, 0.01);
      put(TileType.MOUNTAIN, 0.99);
      put(TileType.HILLS, 0.5);
    }};

  // Super table of valid primary resources available given a tile type.
  // Matches the "Valid Output Resources" grid in Statistics.xlsx.
  public static final Map<Resource, Map<TileType, Boolean>>
    valid_resource_tiles = new Hashtable<Resource, Map<TileType, Boolean>>()
    {{
      put(Resource.LOGS, new Hashtable<TileType, Boolean>()
      {{
        put(TileType.FOREST, true);
        put(TileType.HILLS, true);
      }});
      put(Resource.METAL, new Hashtable<TileType, Boolean>()
      {{
        put(TileType.HILLS, true);
        put(TileType.MOUNTAIN, true);
      }});
      put(Resource.CP, new Hashtable<TileType, Boolean>()
      {{
        put(TileType.HILLS, true);
        put(TileType.MOUNTAIN, true);
      }});
      put(Resource.GEMS, new Hashtable<TileType, Boolean>()
      {{
        put(TileType.MOUNTAIN, true);
      }});
      put(Resource.STONE, new Hashtable<TileType, Boolean>()
      {{
        put(TileType.FOREST, true);
        put(TileType.HILLS, true);
        put(TileType.MOUNTAIN, true);
      }});
      put(Resource.WHEAT, new Hashtable<TileType, Boolean>()
      {{
        put(TileType.GRASSLAND, true);
      }});
      put(Resource.LIVESTOCK, new Hashtable<TileType, Boolean>()
      {{
        put(TileType.GRASSLAND, true);
        put(TileType.FOREST, true);
        put(TileType.HILLS, true);
      }});
      put(Resource.FIBERS, new Hashtable<TileType, Boolean>()
      {{
        put(TileType.GRASSLAND, true);
        put(TileType.FOREST, true);
        put(TileType.HILLS, true);
      }});
    }};

  // Terrain each harvesting Occupation can work on. Matches the "Valid
  //  Occupations" grid in Statistics.xlsx. Occupations not listed here can
  //  work on any terrain.
  public static final Map<Occupation, Set<TileType>> valid_occupation_tiles =
    new EnumMap<Occupation, Set<TileType>>(Occupation.class)
    {{
      put(Occupation.LUMBERJACK, EnumSet.of(TileType.FOREST, TileType.HILLS));
      put(Occupation.MINER, EnumSet.of(TileType.HILLS, TileType.MOUNTAIN));
      put(Occupation.FARMER, EnumSet.of(TileType.GRASSLAND, TileType.FOREST, TileType.HILLS));
    }};

  // Whether Occupation 'o' can work on terrain 't'
  public static boolean isOccupationValidOn(Occupation o, TileType t)
  {
    Set<TileType> valid = valid_occupation_tiles.get(o);
    return valid == null || valid.contains(t);
  }

  // NOTE - What each infrastructure level takes to build and keep up is
  //  in Infrastructure.

  // Super table of valid resource conversions: for each crafted product,
  //  the inputs of its PRIMARY recipe (amount of each input per product).
  // NOTE - Built from Recipe.ALL, where every recipe (including alternatives
  //  such as stone or iron TOOLS) is defined. Edit that list, not this table.
  // NOTE2 - If any resource does not have a recipe, this means that
  //  it is either primary or an occupation's job is to create it
  public static final Map<Resource, Map<Resource, Double>>
    recipes = new EnumMap<Resource, Map<Resource, Double>>(Resource.class);

  static
  {
    for (Recipe recipe : Recipe.ALL)
    {
      if (!recipes.containsKey(recipe.product))
      {
        recipes.put(recipe.product, recipe.inputs);
      }
    }
  }

  public static final int max_infrastructure = 10;

  public static int max_neighbors = 6;
  // Size of tile in km
  public static final int tile_size = 1;

  // Fraction of road wear that remains after a year without travel
  public static final double road_decay_per_year = 0.8;
  // How much more food than it eats a village aims to make (0.2 = 20%)
  public static final double FOOD_SURPLUS = 0.2;

  // FIELDS
  // A FARMER needs a cleared field to farm at full output. Farmers without
  //  one scratch at uncleared ground for UNCLEARED_YIELD of the output, and
  //  clear land instead (if the village has TOOLS). Until there are enough
  //  fields to feed everyone by farming (plus FIELD_HEADROOM), idle LABORERs,
  //  SCOUTs and GUARDs with tools help clear too.
  // A tile only has room for so many fields (FIELD_CAPACITY, by terrain).
  //  Terrain with no room for fields (no WHEAT) isn't limited.
  public static final Map<TileType, Integer> FIELD_CAPACITY = new EnumMap<TileType, Integer>(TileType.class)
    {{
      put(TileType.GRASSLAND, 80);
    }};
  public static final double UNCLEARED_YIELD = 0.25;
  // When deciding on millers, a stockpile of WHEAT counts as this many
  //  weeks' worth of grain coming in
  public static final int WHEAT_STORE_WEEKS = 10;
  // Fields one worker with a tool clears in a week (10 worker-weeks a field)
  public static final double CLEAR_RATE = 0.1;
  // Fields a week one worker clears by hand, without a tool
  public static final double CLEAR_RATE_BY_HAND = 0.02;
  // Clear a few more fields than there are farmers, ready for growth
  public static final int FIELD_HEADROOM = 5;

  // WILD GAME
  // Every tile has wild game, measured in MEAT (one unit feeds one person
  //  for a day). It regrows each year towards GAME_CAPACITY. HUNTERs catch
  //  it from the land around their village (see TileManager.hunt); the
  //  fewer animals are left, the less each hunter catches.
  public static final Map<TileType, Integer> GAME_CAPACITY = new EnumMap<TileType, Integer>(TileType.class)
    {{
      put(TileType.FOREST, 1500);
      put(TileType.HILLS, 1000);
      put(TileType.GRASSLAND, 600);
      put(TileType.MOUNTAIN, 300);
      put(TileType.SEA, 0);
    }};
  // Yearly regrowth rate (logistic: fastest at half capacity)
  public static final double GAME_REGROWTH_PER_YEAR = 0.3;
  // MEAT one hunter catches in a week where game is at full capacity
  public static final double HUNT_RATE_PER_WEEK = 35.0;

  // Chance that a traveller dies entering a tile of this terrain in the
  //  wild, far from any settlement and roads. TileManager.getHazard()
  //  lowers this near settlements and on well-used roads.
  // Tuned so an expedition loses roughly 10-20% of its people over a trip of
  //  a few dozen tiles.
  // TODO - Weather, monsters, bandits etc. will add to this per tile.
  public static final Map<TileType, Double> terrain_hazard = new EnumMap<TileType, Double>(TileType.class)
    {{
      put(TileType.GRASSLAND, 0.003);
      put(TileType.FOREST, 0.006);
      put(TileType.HILLS, 0.010);
      put(TileType.MOUNTAIN, 0.020);
      // Impassable on foot; only used when scoring an area that includes sea
      put(TileType.SEA, 0.0);
    }};
  public static final double max_terrain_hazard = 0.020;

  // Map image palette for terrain that can't be read from the elevation
  //  shading of the ismaia maps. A pixel within 'palette_tolerance' of one
  //  of these colors becomes that TileType. Paint FOREST/HILLS with these
  //  colors to get those tiles.
  // Every other pixel uses the shading rule in getTypeFromColor().
  public static final Map<TileType, Color> map_palette = new EnumMap<TileType, Color>(TileType.class)
    {{
      put(TileType.FOREST, new Color(34, 110, 50));
      put(TileType.HILLS, new Color(150, 130, 90));
    }};
  // Max RGB distance from a palette color to count as a match
  public static final int palette_tolerance = 30;

  // POLICY VARIABLES
  // Valid numbers 0-10
  private int infrastructure;
  // Whether we automatically try to upgrade infrastructure in a given
  // update call.
  private Boolean auto_upgrade = false;
  // Sends expeditions on its own to find resources it has run out of
  //  (see TileManager.resourceExpeditions)
  private boolean auto_expeditions = false;
  // The job this village exists for (e.g. MINERs at a quarry founded to
  //  supply STONE). Food retraining leaves them be unless people starve.
  private Occupation specialty = null;
  // Jobs worked to supply other settlements (the specialty, plus any a
  //  trading partner commissioned, e.g. MINERs at a lumber camp on hills).
  //  Food retraining leaves them be unless people starve.
  private final Set<Occupation> trade_jobs = EnumSet.noneOf(Occupation.class);
  // Food sold to other settlements: this week's, and a running average
  //  per week. A village grows that much extra (see update), so selling
  //  food doesn't eat into its own stores.
  private int food_sold_this_week = 0;
  private double food_exports_per_week = 0.0;
  // Weight of the latest week in the running average
  public static final double EXPORT_AVERAGE_WEIGHT = 0.1;
  // How much LOGS and STONE the land here holds naturally; what's taken
  //  grows back towards it slowly (see regrowMaterials)
  private final Map<Resource, Integer> natural = new EnumMap<Resource, Integer>(Resource.class);
  // Unpaid upkeep: weeks' worth, and materials still owed
  private double disrepair = 0.0;
  private final Map<Resource, Double> upkeep_owed = new EnumMap<Resource, Double>(Resource.class);
  // Workers set aside from their jobs for a week, by who set them aside
  //  (a construction project's crew, upkeep). Like trainees, they eat but
  //  don't do their usual work.
  private final Map<String, Map<Occupation, Integer>> reserved = new LinkedHashMap<String, Map<Occupation, Integer>>();
  private double tax_rate = 0.0;
  // NOTE - A double so the small weekly road decay isn't lost to rounding
  private double pop_traveled = 1;
  // How many starved to death on the most recent update
  private int starved_last_tick = 0;
  // Cleared fields (see FIELDS)
  private double fields = 0.0;
  // Wild game on this tile, in MEAT
  private double game = -1.0;
  // MEAT one more hunter here would catch this week (set by TileManager)
  private double hunt_yield = 0.0;
  // When workers were last retrained from one food job into another, keyed
  //  "FROM>TO". Used to stop villages swapping them back and forth.
  private Map<String, Long> last_food_move = new HashMap<String, Long>();
  // Weeks before workers retrained into a food job may be moved straight
  //  back out again (unless people are about to go hungry)
  public static final int RETRAIN_COOLDOWN_WEEKS = 13;

  private TileType type;
  private Color color;
  private Coordinate coord;
  // Fixed job rates and harvest weights; not saved, rebuilt on load
  private transient OccupationManager o_manager;

  // Loading a saved world: rebuild what isn't saved
  private void readObject(java.io.ObjectInputStream in) throws java.io.IOException, ClassNotFoundException
  {
    in.defaultReadObject();
    o_manager = new OccupationManager();
    neighbors = new Hashtable<Direction, Tile>();
  }
  private Map<Resource, Integer> resources;
  // Links to the tiles around this one. Not saved: following them tile by
  //  tile would recurse across the whole map; TileManager relinks on load.
  private transient Map<Direction, Tile> neighbors;
  private Population pop;

  private Policy tile_policy;

  // Who owns what here, and prices (see Market). Made when first needed, so
  //  worlds saved before there were markets get one too. A tile in a
  //  Settlement uses the settlement's market instead.
  private Market market;
  // The settlement this tile is part of (see TileManager.regroup), or null
  private Settlement settlement;

  public Market getMarket()
  {
    if (settlement != null) return settlement.getMarket();
    if (market == null) market = new Market();
    return market;
  }

  // This tile's own market (not its settlement's); null if it has none
  public Market getOwnMarket() { return market; }
  public void setOwnMarket(Market m) { market = m; }

  public Settlement getSettlement() { return settlement; }

  // Join settlement 's' (null to leave), using 'store' as this tile's
  //  stockpile from now on (the settlement's, or a fresh one on leaving)
  public void setSettlement(Settlement s, Map<Resource, Integer> store)
  {
    settlement = s;
    resources = store;
  }

  // Where this tile's market runs: its settlement, or the tile itself
  public MarketPlace marketPlace()
  {
    return settlement != null ? settlement : this;
  }

  public Map<Occupation, Double> members()
  {
    return Market.members(pop);
  }

  public int countOf(Occupation o)
  {
    return pop.queryNumOfOccupation(o);
  }

  // 'q' of 'r' made by workers of 'o': theirs to sell
  public void addProduced(Occupation o, Resource r, int q)
  {
    if (q <= 0) return;
    addResource(r, q);
    getMarket().credit(o, r, q);
    if (r == Resource.WHEAT || Food.isFood(r)) food_grown += q;
  }

  // Food this tile's land gives (WHEAT grown, MEAT caught) and its people
  //  eat, each week on average lately: in a settlement, the tiles that grow
  //  more than they eat feed the others (shown on the Trade map)
  private int food_grown = 0;
  private double avg_food_grown = 0.0;
  private double avg_food_eaten = 0.0;
  public static final double FOOD_AVERAGE_WEIGHT = 0.1;

  public double getFoodGrown() { return avg_food_grown; }
  public double getFoodEaten() { return avg_food_eaten; }

  public Tile(TileType type, Coordinate c)
  {
    this.type = type;
    this.coord = c;
    this.infrastructure = 0;
    this.pop = new Population();
    this.o_manager = new OccupationManager();
    initialize(false);
  }

  public Tile(Color c, Coordinate coord)
  {
    // Define tile type based on color provided
    this.type = getTypeFromColor(c);
    this.coord = coord;
    this.color = c;
    this.infrastructure = 0;
    this.pop = new Population();
    this.o_manager = new OccupationManager();
    initialize(false);
  }

  public Tile(TileType type)
  {
    this.type = type;
    this.coord = new Coordinate(0,0);
    this.infrastructure = 0;
    this.pop = new Population();
    this.o_manager = new OccupationManager();
    this.neighbors = new Hashtable<Direction, Tile>();
    this.resources = new EnumMap<Resource, Integer>(Resource.class);
    this.tile_policy = new Policy();
  }

  private final void initialize(Boolean provide_color)
  {
    neighbors = new Hashtable<Direction, Tile>();
    // NOTE - EnumMap keeps a fixed iteration order, which keeps runs reproducible
    resources = new EnumMap<Resource, Integer>(Resource.class);
    tile_policy = new Policy();
    instantiate_resources(provide_color);
  }

  // Instantiate the presence of resources in the tile
  private void instantiate_resources(Boolean provide_color)
  {
    Random rand = Sim.rng;
    switch (type)
    {
      case FOREST:
        if (provide_color) color = Color.WHITE;
        resources.put(Resource.LOGS, rand.nextInt(900));
        resources.put(Resource.STONE, rand.nextInt(90));
        resources.put(Resource.WHEAT, rand.nextInt(10));
        break;
      case GRASSLAND:
        if (provide_color) color = Color.GREEN;
        resources.put(Resource.WHEAT, rand.nextInt(900));
        resources.put(Resource.STONE, rand.nextInt(90));
        resources.put(Resource.LOGS, rand.nextInt(10));
        break;
      case MOUNTAIN:
        if (provide_color) color = Color.GRAY;
        resources.put(Resource.STONE, rand.nextInt(900));
        resources.put(Resource.METAL, rand.nextInt(90));
        resources.put(Resource.GEMS, rand.nextInt(10));
        break;
      case SEA:
        if (provide_color) color = Color.BLUE;
      default:
        break;
    }
    // What the land holds naturally, so taken materials can grow back
    for (Resource r : REGROWTH_PER_YEAR.keySet())
    {
      natural.put(r, resources.getOrDefault(r, 0));
    }
    // Inject 0 copper pieces
    resources.put(Resource.CP, 0);
  }

  // Decide a map pixel's TileType.
  // 1. Painted terrain: a close match to a 'map_palette' color.
  // 2. Otherwise read the elevation shading of the ismaia maps:
  //    blue-dominant => SEA, green-dominant (lowlands through the cream
  //    uplands) => GRASSLAND, anything else (tan/brown highlands) => MOUNTAIN
  public static TileType getTypeFromColor(Color color)
  {
    int r = color.getRed();
    int g = color.getGreen();
    int b = color.getBlue();
    for (Map.Entry<TileType, Color> entry : map_palette.entrySet())
    {
      Color p = entry.getValue();
      int dr = r - p.getRed();
      int dg = g - p.getGreen();
      int db = b - p.getBlue();
      if (dr * dr + dg * dg + db * db <= palette_tolerance * palette_tolerance)
      {
        return entry.getKey();
      }
    }
    if (g > r && g > b) return TileType.GRASSLAND;
    else if (b > g && b > r) return TileType.SEA;
    else return TileType.MOUNTAIN;
  }

  public Color getTileColor()
  {
    switch (type)
    {
      case FOREST:
        return new Color(34, 110, 50);
      case GRASSLAND:
        return Color.GREEN;
      case HILLS:
        return new Color(150, 130, 90);
      case MOUNTAIN:
        return Color.GRAY;
      case SEA:
        return Color.BLUE;
      default:
        break;
    }
    return null;
  }

  public String toString()
  {
    return type.name() + " " + coord.toString() + " " + infrastructure;
  }

  public void printTile()
  {
    System.out.println(toString());
    System.out.println(resources.toString());
    pop.printPopulation();
  }

  public TileType getTileType()
  {
    return type;
  }

  public Policy getPolicy()
  {
    return tile_policy;
  }

  public Color getColor()
  {
    return color;
  }

  public Coordinate getCoordinate()
  {
    return coord;
  }

  public int getInfrastructureLevel()
  {
    return infrastructure;
  }

  public Map<Resource, Integer> getResources()
  {
    return resources;
  }

  public int getResourceQuantity(Resource r)
  {
    if (resources.get(r) != null)
    {
      return resources.get(r);
    }
    // This resource doesn't exist here, so return 0
    return 0;
  }

  // Extract a Resource 'r' and return the amount extracted
  public int extractResource(Resource r, int quantity)
  {
    int num_available = getResourceQuantity(r);
    // This resource doesn't exist here, so return 0
    if (num_available <= 0)
    {
      resources.remove(r);
      return 0;
    }
    // We're extracting a quantity less than we have, so update the remaining
    if (quantity < num_available)
    {
      resources.put(r, num_available - quantity);
      return quantity;
    }
    // Values are the same, so remove the resource
    // OR
    // We've been asked to extract more than we have, so just remove the
    //  resource and return what we did extract
    else if (quantity >= num_available)
    {
      resources.remove(r);
      return num_available;
    }
    // Shouldn't get here
    return -1;
  }

  public void addResource(Resource r, int quantity)
  {
    if (resources.get(r) == null)
    {
      resources.put(r, quantity);
    }
    else
    {
      resources.put(r, resources.get(r) + quantity);
    }
  }

  public boolean getAutoExpeditions() { return auto_expeditions; }
  public void setAutoExpeditions(boolean on) { auto_expeditions = on; }
  public Occupation getSpecialty() { return specialty; }
  public void addFoodSold(int n) { food_sold_this_week += n; }
  public double getFoodExportsPerWeek() { return food_exports_per_week; }
  public void setSpecialty(Occupation o)
  {
    specialty = o;
    if (o != null) trade_jobs.add(o);
  }
  public Set<Occupation> getTradeJobs() { return trade_jobs; }

  // BREAD a week one worker of 'o' earns by trade: what they harvest here
  //  at Trade.VALUE
  public double tradeValuePerWorker(Occupation o)
  {
    Map<Resource, Double> made = o_manager.performHarvest(o, infrastructure, type);
    if (made == null) return 0.0;
    double value = 0.0;
    for (Map.Entry<Resource, Double> m : made.entrySet())
    {
      value += m.getValue() * Trade.VALUE.getOrDefault(m.getKey(), 0.0);
    }
    return value;
  }
  public void addTradeJob(Occupation o) { trade_jobs.add(o); }

  // Share of the land's natural LOGS and STONE that grows back in a year
  //  once taken: trees regrow; loose stone only turns up slowly (frost,
  //  streams, ploughing)
  public static final Map<Resource, Double> REGROWTH_PER_YEAR = new EnumMap<Resource, Double>(Resource.class);
  static
  {
    REGROWTH_PER_YEAR.put(Resource.LOGS, 0.10);
    REGROWTH_PER_YEAR.put(Resource.STONE, 0.01);
  }

  public int getNatural(Resource r) { return natural.getOrDefault(r, 0); }
  public void setNatural(Resource r, int n) { natural.put(r, Math.max(0, n)); }

  // Taken LOGS and STONE grow back towards what the land naturally holds
  private void regrowMaterials()
  {
    for (Map.Entry<Resource, Double> g : REGROWTH_PER_YEAR.entrySet())
    {
      int cap = natural.getOrDefault(g.getKey(), 0);
      int have = getResourceQuantity(g.getKey());
      if (cap <= 0 || have >= cap) continue;
      int grow = Math.min(cap - have, Sim.roundStochastic(cap * Sim.perTick(g.getValue())));
      if (grow > 0) addResource(g.getKey(), grow);
    }
  }

  public void setAutoUpgrade(Boolean auto)
  {
    auto_upgrade = auto;
  }

  public void setTaxRate(Double rate)
  {
    if (rate >= 0.0)
    {
      tax_rate = rate;
    }
    else
    {
      tax_rate = 0.0;
    }
  }

  public Boolean setNeighbor(Direction d, Tile t)
  {
    if (neighbors.get(d) != null)
    {
      System.out.println("ERROR - Direction %s already assigned!" + d);
      return false;
    }
    if (t == null || t == this)
    {
      System.out.println("WARNING - Invalid Tile, cannot assign as neighbor");
      return false;
    }
    neighbors.put(d, t);
    return true;
  }

  public void printNeighbors()
  {
    System.out.println("Neighbors for tile - " + toString() + " are as follows: ");
    for (Map.Entry<Direction, Tile> entry : neighbors.entrySet())
    {
      System.out.println(entry.getKey().name() + " - " + entry.getValue().toString());
    }
  }

  // // Return enumerated list of resources available in the tile
  // public Enumeration getResourcesAvailable()
  // {
  //   if (resources == null)
  //   {
  //     System.out.println("ERROR - No resources found!");
  //     return null;
  //   }
  //   return resources.keys();
  // }

  // Wear down the road based on the population that moved.
  // The more creatures traveling in a given route, the easier
  //  it is for future creatures to travel the same route.
  public void migrate(int pop)
  {
    pop_traveled += pop;
  }

  public void migrate(Population p)
  {
    if (p != null)
    {
      // TODO - Support dynamic resource and populations in Tiles
      // i.e. allow resources and populations to exist in Tiles only
      //  during a single cycle as if they're traveling to a destination
      pop_traveled += p.getPopulation();
      pop.absorbPopulation(p);
    }
  }

  // As infrastructure increases, so does the average km/h
  // Return how long, in minutes, to traverse a tile based on
  //  infrastructure level
  // Cost = Time = env_f + pop_traveled + inf
  // => 60% env, 25% road, 15% inf
  // Base rate is 3 kph, the following parameters either
  //  increase or decrease this:
  // Environment => 60% weight
  // Road Travel => 30% weight
  // Infrastructure => 10% weight
  //
  // If ENV = 90% => 90 + 0.6 * 0.1 = .96
  // If RT = 1500 => 3.17 * 0.3 => 0.95
  // If inf = 5 => 5 / 10 => 0.5
  // ... => 3 * ( (0.6 * - 0.1) + (0.3 * 0.95) + (0.1 * 0.5) )
  // 2 * (1 + ( (0.6 * - 0.9) + (0.3 * 4.17) + (0.1 * (6 / 10)) ))
  public Double getTravelTime()
  {
    return travelTime(type, pop_traveled, infrastructure);
  }

  // Minutes to cross a tile of 'type' with 'road_use' and 'infrastructure'
  //  (see getTravelTime)
  public static double travelTime(TileType type, double road_use, int infrastructure)
  {
    double base_rate = 2.0;
    double env_rate = env_travel_weight.getOrDefault(type, 0.0);
    return 60 / (base_rate * (1 + (0.6 - env_rate) + (0.3 * Math.log10(Math.max(1.0, road_use)))
                              + (0.1 * ((float)infrastructure / max_infrastructure))));
  }

  // Set the infrastructure level directly (starting villages, finished
  //  construction projects, tests)
  public void setInfrastructureLevel(int level)
  {
    infrastructure = Math.max(0, Math.min(max_infrastructure, level));
  }

  // Weeks' worth of unpaid upkeep (see Infrastructure.DISREPAIR_WEEKS)
  public double getDisrepair()
  {
    return disrepair;
  }

  public void setDisrepair(double d)
  {
    disrepair = Math.max(0.0, d);
  }

  // Upkeep materials owed but not yet paid
  public Map<Resource, Double> getUpkeepOwed()
  {
    return upkeep_owed;
  }

  public Double getTaxRate()
  {
    if (tile_policy != null)
    {
      return tile_policy.getTaxRate();
    }
    System.out.println("ERROR - No policy found in Tile.getTaxRate()!");
    return 0.0;
  }

  public Population getPopulation()
  {
    return pop;
  }

  // How worn in the roads are. Grows as creatures travel through and
  //  decays over time; higher means faster travel.
  public double getRoadUse()
  {
    return pop_traveled;
  }

  public Boolean getAutoUpgrade()
  {
    return auto_upgrade;
  }

  // How many starved to death on the most recent update
  public int getStarvedLastTick()
  {
    return starved_last_tick;
  }

  public double getFields()
  {
    return fields;
  }

  public void setFields(double f)
  {
    fields = Math.max(0.0, Math.min(f, getFieldCapacity()));
  }

  // Most fields this tile has room for (0 = fields don't apply here)
  public int getFieldCapacity()
  {
    return FIELD_CAPACITY.getOrDefault(type, 0);
  }

  // Effective number of full-time farmers: those with a field count fully,
  //  the rest at UNCLEARED_YIELD
  public double farmingStrength(double farmers)
  {
    if (getFieldCapacity() == 0) return farmers;
    return Math.min(farmers, fields) + UNCLEARED_YIELD * Math.max(0.0, farmers - fields);
  }

  public double getGame()
  {
    if (game < 0) game = getGameCapacity();
    return game;
  }

  public int getGameCapacity()
  {
    return GAME_CAPACITY.getOrDefault(type, 0);
  }

  // Take up to 'amount' game. Returns how much was taken.
  public double takeGame(double amount)
  {
    double took = Math.min(getGame(), Math.max(0.0, amount));
    game -= took;
    return took;
  }

  public double getHuntYield()
  {
    return hunt_yield;
  }

  public void setHuntYield(double y)
  {
    hunt_yield = y;
  }

  // A week of wild game breeding back towards capacity
  private void regrowGame()
  {
    int cap = getGameCapacity();
    if (cap <= 0) return;
    double g = getGame();
    // A few animals always wander in, so game never dies out entirely
    g += Sim.perTick(GAME_REGROWTH_PER_YEAR) * Math.max(g, cap * 0.02) * (1.0 - g / cap);
    game = Math.max(0.0, Math.min(cap, g));
  }

  // Fields needed to feed everyone here by farming, plus FIELD_HEADROOM
  public int getFieldsWanted()
  {
    double per_farmer = getWheatPerFarmer();
    int farmers = getAvailable(Occupation.FARMER);
    // Wheat needed to bake enough bread for everyone, with the surplus a
    //  village aims for (see FOOD_SURPLUS) so it has room to grow
    double wheat_needed = pop.getBreadNeededPerWeek() * (1.0 + FOOD_SURPLUS)
                          * recipes.get(Resource.BREAD).get(Resource.WHEAT);
    int to_feed = per_farmer > 0 ? (int)Math.ceil(wheat_needed / per_farmer) : 0;
    return Math.max(farmers, to_feed) + FIELD_HEADROOM;
  }

  // Farmers without a field clear land; until there are enough fields
  //  (getFieldsWanted), idle laborers, scouts and guards help. One worker
  //  per TOOLS in the village.
  void clearFields()
  {
    int cap = getFieldCapacity();
    if (cap == 0 || fields >= cap) return;
    int farmers = getAvailable(Occupation.FARMER);
    int clearers = Math.max(0, farmers - (int)Math.floor(fields));
    if (fields < getFieldsWanted())
    {
      clearers += Math.max(0, getAvailable(Occupation.LABORER) - laborers_on_food)
                + getAvailable(Occupation.SCOUT) + getAvailable(Occupation.GUARD);
    }
    if (clearers <= 0) return;
    // One worker per tool clears at the full rate; the rest by hand
    int with_tools = Math.min(clearers, getResourceQuantity(Resource.TOOLS));
    int by_hand = clearers - with_tools;
    int before = (int)Math.floor(fields);
    fields = Math.min(cap, fields + with_tools * CLEAR_RATE + by_hand * CLEAR_RATE_BY_HAND);
    int cleared = (int)Math.floor(fields) - before;
    if (cleared > 0)
    {
      events.add(String.format("%d workers (%d with tools) cleared %d field%s (%d of %d cleared)", clearers,
        with_tools, cleared, cleared == 1 ? "" : "s", (int)Math.floor(fields), cap));
    }
  }

  // ---------------------------------------------------------------------
  // Production orders, training, and events
  // ---------------------------------------------------------------------

  // What makers have been asked to make, and how many are still to make.
  //  Makers work through these before their default recipe. Set each week by
  //  the planner (Project); cleared with clearProductionOrders().
  private LinkedHashMap<Recipe, Integer> production_orders = new LinkedHashMap<Recipe, Integer>();
  // People being retrained. They don't work but still eat.
  private ArrayList<Training.Batch> training = new ArrayList<Training.Batch>();
  // Laborers put on farming/milling this week (not free to gather)
  private int laborers_on_food = 0;
  // Things that happened here, for TileManager to put in the event log
  private ArrayList<String> events = new ArrayList<String>();

  public void clearProductionOrders()
  {
    production_orders.clear();
  }

  // Ask makers here to make 'quantity' more with 'recipe'
  public void addProductionOrder(Recipe recipe, int quantity)
  {
    if (quantity > 0)
    {
      production_orders.merge(recipe, quantity, Integer::sum);
    }
  }

  public Map<Recipe, Integer> getProductionOrders()
  {
    return production_orders;
  }

  public ArrayList<Training.Batch> getTraining()
  {
    return training;
  }

  public int getLaborersOnFood()
  {
    return laborers_on_food;
  }

  // Creatures of Occupation 'o' that are free to work (not in training)
  public int getAvailable(Occupation o)
  {
    int n = pop.queryNumOfOccupation(o);
    for (Training.Batch b : training)
    {
      if (b.current == o) n -= b.count;
    }
    n -= getReserved(o);
    return Math.max(0, n);
  }

  // Workers of 'o' set aside this week (crews, upkeep)
  public int getReserved(Occupation o)
  {
    int n = 0;
    for (Map<Occupation, Integer> m : reserved.values())
    {
      n += m.getOrDefault(o, 0);
    }
    return n;
  }

  // Everyone 'owner' has set aside, by Occupation
  public Map<Occupation, Integer> getReservedBy(String owner)
  {
    Map<Occupation, Integer> m = reserved.get(owner);
    return m == null ? Collections.<Occupation, Integer>emptyMap() : m;
  }

  // Let 'owner''s workers go back to their jobs
  public void releaseReserved(String owner)
  {
    reserved.remove(owner);
  }

  // Jobs spare workers are taken from for crews, in order. Food workers come
  //  last and only if 'food_workers' (MILLERs are never taken: milling is
  //  usually what holds bread back).
  private static final Occupation[] SPARE_FOR_CREWS = {
    Occupation.LABORER, Occupation.HIRELING, Occupation.PEASANT, Occupation.ADVENTURER,
    Occupation.SCOUT, Occupation.GUARD };
  private static final Occupation[] FOOD_FOR_CREWS = { Occupation.FARMER, Occupation.HUNTER };

  // Set aside up to 'n' workers for 'owner' (replacing whoever it had
  //  before). In order: spare workers; FARMERs and HUNTERs if
  //  'food_workers'; then anyone else (crafters, ...; MILLERs only if
  //  'food_workers'); and last the village's trade jobs, always leaving at
  //  least one at each. Returns how many were set aside.
  // NOTE - Without the last two, a lumber camp (all lumberjacks, miners and
  //  woodcrafters) could never build or keep up its infrastructure.
  public int reserveWorkers(String owner, int n, boolean food_workers)
  {
    reserved.remove(owner);
    Map<Occupation, Integer> crew = new EnumMap<Occupation, Integer>(Occupation.class);
    int got = 0;
    List<Occupation> order = new ArrayList<Occupation>(Arrays.asList(SPARE_FOR_CREWS));
    if (food_workers) order.addAll(Arrays.asList(FOOD_FOR_CREWS));
    for (Occupation o : Occupation.values())
    {
      if (order.contains(o) || trade_jobs.contains(o)) continue;
      if (Arrays.asList(FOOD_FOR_CREWS).contains(o)) continue;
      if (o == Occupation.MILLER && !food_workers) continue;
      order.add(o);
    }
    order.addAll(trade_jobs);
    for (Occupation o : order)
    {
      if (got >= n) break;
      int free = getAvailable(o);
      if (o == Occupation.LABORER) free -= laborers_on_food;
      if (trade_jobs.contains(o)) free -= 1;
      int take = Math.min(n - got, Math.max(0, free));
      if (take > 0)
      {
        crew.put(o, take);
        got += take;
      }
    }
    if (got > 0) reserved.put(owner, crew);
    return got;
  }

  // Trainees on their way to becoming 'goal' for 'owner' (null = anyone)
  public int getInTraining(Occupation goal, String owner)
  {
    int n = 0;
    for (Training.Batch b : training)
    {
      if (b.goal == goal && (owner == null || owner.equals(b.owner))) n += b.count;
    }
    return n;
  }

  // Set aside 'count' free creatures of Occupation 'from' to train along
  //  'path' (from Training.path). Returns how many were set aside.
  public int startTraining(String owner, Occupation from, List<Occupation> path, int count)
  {
    if (path == null || path.isEmpty())
    {
      return 0;
    }
    return startTraining(owner, from, path, count, false);
  }

  // As above; 'free_materials' for apprentices (no materials needed)
  public int startTraining(String owner, Occupation from, List<Occupation> path, int count, boolean free_materials)
  {
    if (path == null || path.isEmpty())
    {
      return 0;
    }
    int n = Math.min(count, getAvailable(from));
    if (n > 0)
    {
      Training.Batch batch = new Training.Batch(owner, from, path, n);
      batch.free_materials = free_materials;
      training.add(batch);
      events.add(String.format("%s: %d %s set aside to train as %s (%s, about %d weeks)", owner, n, from,
        path.get(path.size() - 1), path, Training.weeks(path)));
    }
    return n;
  }

  // Materials still needed to start waiting training steps here
  public Map<Resource, Integer> getTrainingMaterialsNeeded()
  {
    Map<Resource, Integer> need = new EnumMap<Resource, Integer>(Resource.class);
    for (Training.Batch b : training)
    {
      if (!b.started && !b.free_materials)
      {
        for (Map.Entry<Resource, Integer> m : Training.costOf(b.next()).materials.entrySet())
        {
          need.merge(m.getKey(), m.getValue() * b.count, Integer::sum);
        }
      }
    }
    return need;
  }

  // A week of training. A step starts once its materials are here (they're
  //  used up), and finishes after its weeks; trainees then convert and move
  //  on to the next step, or rejoin the workforce.
  private void progressTraining()
  {
    for (Training.Batch b : new ArrayList<Training.Batch>(training))
    {
      // Trainees may have died; never train more than exist
      b.count = Math.min(b.count, pop.queryNumOfOccupation(b.current));
      if (b.count <= 0)
      {
        training.remove(b);
        continue;
      }
      if (!b.started)
      {
        Map<Resource, Integer> materials = b.free_materials
          ? Collections.<Resource, Integer>emptyMap() : Training.costOf(b.next()).materials;
        boolean have_all = true;
        for (Map.Entry<Resource, Integer> m : materials.entrySet())
        {
          if (getResourceQuantity(m.getKey()) < m.getValue() * b.count) have_all = false;
        }
        if (!have_all)
        {
          continue;
        }
        for (Map.Entry<Resource, Integer> m : materials.entrySet())
        {
          extractResource(m.getKey(), m.getValue() * b.count);
        }
        b.started = true;
        b.weeks_left = Training.costOf(b.next()).weeks;
      }
      b.weeks_left--;
      if (b.weeks_left <= 0)
      {
        Occupation next = b.remaining.removeFirst();
        int converted = pop.modifyOccupation(b.current, next, b.count);
        b.count = Math.max(0, converted);
        b.current = next;
        b.started = false;
        if (b.remaining.isEmpty())
        {
          training.remove(b);
          events.add(String.format("%s: %d trained as %s", b.owner, b.count, next));
        }
      }
    }
  }

  // Note something that happened here for the event log
  public void addEvent(String message)
  {
    events.add(message);
  }

  // Take the events noted since last time
  public ArrayList<String> drainEvents()
  {
    ArrayList<String> out = events;
    events = new ArrayList<String>();
    return out;
  }

  private int gcd(int a, int b)
  {
    while (b > 0)
    {
      int temp = b;
      b = a % b;
      a = temp;
    }
    return a;
  }

  private int lcm(int a, int b)
  {
    return a * (b / gcd(a, b));
  }

  // Whether Occupation 'o' can harvest anything on this Tile's terrain.
  // 1. The Occupation must be allowed on this terrain (valid_occupation_tiles)
  // 2. At least one resource it gathers must exist here (valid_resource_tiles)
  // NOTE - It then only harvests the resources that exist here, e.g. a
  //  FARMER in a FOREST gathers FIBERS but no WHEAT.
  private boolean isValidHarvestTile(Occupation o)
  {
    Map<Resource, Integer> rates = OccupationManager.base_harvest_rates.get(o);
    if (rates == null || !isOccupationValidOn(o, type))
    {
      return false;
    }
    for (Resource r : rates.keySet())
    {
      if (OccupationManager.isHarvestableOn(r, type))
      {
        return true;
      }
    }
    return false;
  }

  // Number of laborers assigned to help Occupation 'o' this tick
  private int getLaborers(Map<Occupation, Integer> labor, Occupation o)
  {
    if (labor == null || labor.get(o) == null)
    {
      return 0;
    }
    return labor.get(o);
  }

  // Go through the occupations of the creatures and harvest
  // resources based on infrastructure available. Amounts are for ONE TICK.
  //
  // 1. Collect primary resources based on policy and available tile type
  // 2. Create secondary resources and products from what is available, in
  //    Occupation declaration order (secondary materials before products)
  // TODO - Return status on any unfulfilled requests
  //
  // NOTE - All harvesting happens before any processing, so the result no
  //  longer depends on which creature happens to come first in the map.
  // NOTE - Creatures of the same Occupation (but different races) are pooled
  //  together so assigned laborers are only counted once per Occupation.
  public void harvest_resources(Map<Occupation, Integer> labor)
  {
    harvestPhase(labor);
    // [1.5] Market: harvesters sell, makers buy their materials, households
    //  buy what they use (see Market). A tile in a Settlement trades in the
    //  settlement's market, which TileManager runs once for all its tiles.
    if (pop.getPopulation() > 0 && settlement == null)
    {
      getMarket().trade(this, atWork(labor));
    }
    craftPhase(labor);
  }

  // Workers of each Occupation at work this week: trainees don't work, nor
  //  do crews set aside for construction or upkeep. Creatures of the same
  //  Occupation (but different races) are pooled together so assigned
  //  laborers are only counted once per Occupation.
  private Map<Occupation, Integer> workingNow()
  {
    Map<Occupation, Integer> workers = new EnumMap<Occupation, Integer>(Occupation.class);
    for (Map.Entry<Creature, Integer> entry : pop.getCreatureList().entrySet())
    {
      workers.merge(entry.getKey().getOccupation(), entry.getValue(), Integer::sum);
    }
    for (Training.Batch b : training)
    {
      if (workers.containsKey(b.current))
      {
        workers.put(b.current, Math.max(0, workers.get(b.current) - b.count));
      }
    }
    for (Map.Entry<Occupation, Integer> w : workers.entrySet())
    {
      w.setValue(Math.max(0, w.getValue() - getReserved(w.getKey())));
    }
    return workers;
  }

  // [1] Harvest primary resources (all harvesting happens before any
  //  processing, so the result doesn't depend on the order of creatures)
  public void harvestPhase(Map<Occupation, Integer> labor)
  {
    Map<Occupation, Map<Resource, Double>> harvester = o_manager.getHarvestPolicy();
    for (Map.Entry<Occupation, Integer> entry : workingNow().entrySet())
    {
      Occupation o = entry.getKey();
      if (harvester.get(o) != null && o_manager.base_harvest_rates.get(o) != null)
      {
        // NOTE : Laborers can ONLY be used for harvesting and specific secondary
        //  Occupations.
        harvestFor(o, entry.getValue(), getLaborers(labor, o));
      }
    }
  }

  // Workers at work this week, for the market: laborers helping millers
  //  count, and each counts productionFactor(infrastructure) times, so
  //  workers from tiles at different levels can be added up
  public Map<Occupation, Double> atWork(Map<Occupation, Integer> labor)
  {
    double factor = OccupationManager.productionFactor(infrastructure);
    Map<Occupation, Double> at_work = new EnumMap<Occupation, Double>(Occupation.class);
    for (Map.Entry<Occupation, Integer> entry : workingNow().entrySet())
    {
      Occupation o = entry.getKey();
      double n = entry.getValue();
      if (o == Occupation.MILLER) n += getLaborers(labor, o) * o_manager.LABORER_RATE;
      if (n > 0.0) at_work.put(o, n * factor);
    }
    return at_work;
  }

  // This week's laborer assignment (see beginWeek)
  public Map<Occupation, Integer> getWeekLabor()
  {
    return week_labor;
  }

  // [2] Secondary resources and products, from what's there now
  public void craftPhase(Map<Occupation, Integer> labor)
  {
    Map<Occupation, Map<Resource, Boolean>> process = o_manager.process_policy;
    for (Map.Entry<Occupation, Integer> entry : workingNow().entrySet())
    {
      Occupation o = entry.getKey();
      if (process.get(o) != null)
      {
        // NOTE : Of the processing Occupations, only MILLERs can use laborers
        int laborers = (o == Occupation.MILLER) ? getLaborers(labor, o) : 0;
        processFor(o, entry.getValue(), laborers);
      }
    }
  }

  // 'n' workers of harvesting Occupation 'o', helped by 'laborers', harvest
  //  for one tick.
  private void harvestFor(Occupation o, int n, int laborers)
  {
    if (!isValidHarvestTile(o))
    {
      return;
    }
    // Harvest for a single worker
    Map<Resource, Double> per_worker = o_manager.performHarvest(o, infrastructure, type);
    if (per_worker == null)
    {
      return;
    }
    double num_workers = n + laborers * o_manager.LABORER_RATE;
    // What's harvested belongs to the workers, laborers helping getting
    //  their share
    double own_share = num_workers > 0.0 ? n / num_workers : 1.0;
    // Farmers without a cleared field only manage UNCLEARED_YIELD
    if (o == Occupation.FARMER)
    {
      num_workers = farmingStrength(num_workers);
    }
    // Iterate in Resource order so the random rounding is reproducible
    for (Resource r : Resource.values())
    {
      Double quantity = per_worker.get(r);
      if (quantity != null)
      {
        int q = Sim.roundStochastic(quantity * num_workers);
        if (r == Resource.WHEAT) food_grown += q;
        addResource(r, q);
        getMarket().credit(o, r, q * own_share);
        getMarket().credit(Occupation.LABORER, r, q * (1.0 - own_share));
      }
    }
  }

  // 'n' workers of processing Occupation 'o', helped by 'laborers', craft
  //  for one tick: first whatever has been ordered from them (see
  //  setProductionOrders), then their default recipe with the time left.
  private void processFor(Occupation o, int n, int laborers)
  {
    double workers = n + laborers * o_manager.LABORER_RATE;
    if (workers <= 0.0)
    {
      return;
    }
    // Fraction of the week still free
    double time = 1.0;
    for (Map.Entry<Recipe, Integer> order : production_orders.entrySet())
    {
      Recipe recipe = order.getKey();
      if (recipe.maker != o || order.getValue() <= 0 || time <= 0.0)
      {
        continue;
      }
      double[] result = make(recipe, workers, time, order.getValue());
      order.setValue(order.getValue() - (int)result[0]);
      time -= result[1];
      // Ordered work is the village's: it keeps what's made, and pays the
      //  makers the value they added
      if (result[0] > 0)
      {
        getMarket().payForWork(marketPlace(), o, valueAdded(recipe) * result[0]);
      }
    }
    // Nothing ordered: their usual product, from their own materials (or
    //  bought from the village's spare), but only while it's wanted (see
    //  DEFAULT_STOCK). What they make is theirs to sell; laborers helping
    //  get their share.
    Recipe usual = getMarket().bestRecipe(marketPlace(), o);
    if (usual != null && time > 0.0)
    {
      int wanted = Integer.MAX_VALUE;
      if (!Food.isFood(usual.product))
      {
        wanted = DEFAULT_STOCK - unreserved(usual.product);
      }
      if (wanted > 0)
      {
        makeOwn(usual, o, n / workers, workers, time, wanted);
      }
    }
  }

  // What one 'recipe' product is worth here over what goes into it
  private double valueAdded(Recipe recipe)
  {
    double v = getMarket().price(recipe.product);
    for (Map.Entry<Resource, Double> in : recipe.inputs.entrySet())
    {
      v -= in.getValue() * getMarket().price(in.getKey());
    }
    return Math.max(0.0, v);
  }

  // Group 'o' makes up to 'max_products' of its usual 'recipe' from what it
  //  owns, topped up from the village's spare (paid for at market price:
  //  BREAD makers pay from what they bake, others from their spare BREAD).
  //  'own_share' of the products are the group's, the rest the laborers'.
  private void makeOwn(Recipe recipe, Occupation o, double own_share, double workers, double time, int max_products)
  {
    Market m = getMarket();
    Map<Resource, Double> usable = new EnumMap<Resource, Double>(Resource.class);
    Map<Resource, Double> own = new EnumMap<Resource, Double>(Resource.class);
    for (Map.Entry<Resource, Double> in : recipe.inputs.entrySet())
    {
      Resource r = in.getKey();
      double mine = Math.min(m.held(o, r), getResourceQuantity(r));
      double spare = m.villageSpare(marketPlace(), r);
      if (recipe.product != Resource.BREAD)
      {
        double money = m.spendable(o) + m.creditRoom(o, recipe, workers, infrastructure);
        spare = Math.min(spare, money / Math.max(1e-9, m.price(r)));
      }
      own.put(r, mine);
      usable.put(r, mine + spare);
    }
    double[] result = make(recipe, workers, time, max_products, usable);
    int made = (int)result[0];
    if (made <= 0) return;
    m.credit(o, recipe.product, made * own_share);
    m.credit(Occupation.LABORER, recipe.product, made * (1.0 - own_share));
    if (recipe.product == Resource.BREAD)
    {
      m.baked(o, made * own_share);
      m.baked(Occupation.LABORER, made * (1.0 - own_share));
    }
    for (Map.Entry<Resource, Double> in : recipe.inputs.entrySet())
    {
      double used = in.getValue() * made;
      double from_own = m.debit(o, in.getKey(), Math.min(used, own.get(in.getKey())));
      if (used - from_own > 1e-9) m.payVillage(o, in.getKey(), used - from_own);
    }
  }

  // Crafters with no orders stop making their usual product once the village
  //  holds this much of it (food excepted). Without a limit, woodcrafters
  //  turned every log into lumber: villages sat on 900,000 lumber while
  //  their upkeep went unpaid for want of a few logs.
  public static final int DEFAULT_STOCK = 500;
  // Years of upkeep materials crafters leave alone
  public static final int UPKEEP_RESERVE_YEARS = 2;

  // What there is of 'r' beyond what the village keeps for upkeep and its
  //  next level (keepForUpkeep)
  public int unreserved(Resource r)
  {
    return Math.max(0, getResourceQuantity(r) - keepForUpkeep(r));
  }

  // How much of 'r' crafters working without orders must leave: a couple of
  //  years of upkeep, plus what the next infrastructure level needs
  public int keepForUpkeep(Resource r)
  {
    int keep = Infrastructure.upkeepPerYear(infrastructure).getOrDefault(r, 0) * UPKEEP_RESERVE_YEARS;
    keep += Infrastructure.materials(infrastructure + 1).getOrDefault(r, 0);
    return keep;
  }

  // Make up to 'max_products' with 'recipe', using 'workers' for 'time' (a
  //  fraction of the week), limited by the inputs on the Tile. Inputs are
  //  taken and products added here.
  // Returns { products made, fraction of the week used }.
  //
  // Inputs that are fractions can't be split, so products come in batches.
  //  For Example: LUMBER needs 1/15 LOGS, so it's made 15 at a time from
  //  one whole log.
  private double[] make(Recipe recipe, double workers, double time, int max_products)
  {
    return make(recipe, workers, time, max_products, null);
  }

  // As above, using no more of each input than 'usable' (null = all there is)
  private double[] make(Recipe recipe, double workers, double time, int max_products, Map<Resource, Double> usable_inputs)
  {
    int batch = recipe.batchSize();
    // How many batches the inputs allow
    long batches = Long.MAX_VALUE;
    for (Map.Entry<Resource, Double> in : recipe.inputs.entrySet())
    {
      double per_batch = in.getValue() * batch;
      double usable = getResourceQuantity(in.getKey());
      if (usable_inputs != null) usable = Math.min(usable, usable_inputs.getOrDefault(in.getKey(), 0.0));
      batches = Math.min(batches, (long)Math.floor(Math.max(0, usable) / per_batch + 1e-9));
    }
    // How many the workers can make in the time they have
    double capacity = workers * recipe.ratePerTick(infrastructure) * time;
    batches = Math.min(batches, Sim.roundStochastic(capacity) / batch);
    // How many are wanted
    if (max_products != Integer.MAX_VALUE)
    {
      batches = Math.min(batches, ((long)max_products + batch - 1) / batch);
    }
    int products = (int)Math.max(0, batches * batch);
    if (products == 0)
    {
      return new double[] { 0, 0.0 };
    }
    for (Map.Entry<Resource, Double> in : recipe.inputs.entrySet())
    {
      extractResource(in.getKey(), (int)Math.round(in.getValue() * products));
    }
    addResource(recipe.product, products);
    double used = capacity > 0.0 ? Math.min(time, time * products / capacity) : time;
    return new double[] { products, used };
  }

  // An order has been issued to modify the 'old_o' Occupation of 'n' creatures to a
  // new Occupation 'new_o'.
  public int processOccupationOrder(Occupation old_o, Occupation new_o, int n)
  {
    if (old_o == null || new_o == null || n < 1)
    {
      System.out.println("ERROR - Invalid input params for OccupationOrder.");
      return -1;
    }
    if (!o_manager.isValidConversion(new_o, old_o))
    {
      // System.out.println("WARNING - Invalid Occupation conversion : " + old_o + " => " + new_o);
      return -1;
    }
    // Utilize Population function and just return its value
    return pop.modifyOccupation(old_o, new_o, n);
  }

  // An order has been issued to generate 'new_o' Occupations.
  public int processOccupationOrder(Occupation new_o, int n)
  {
    if (new_o == null || n < 1)
    {
      System.out.println("ERROR - Invalid input params for OccupationOrder.");
      return -1;
    }
    if (o_manager.occupation_conversion_policy.get(new_o) == null)
    {
      // System.out.println("WARNING - Invalid new_o in conversion policy for OccupationOrder.");
      return -1;
    }
    // Get options on valid old Occupations we can generate from
    Map<Occupation, Integer> options = o_manager.occupation_conversion_policy.get(new_o);
    int leftover = n;
    // Iterate over valid originating occupations and attempt to modify
    for (Map.Entry<Occupation, Integer> entry : options.entrySet())
    {
      if (entry != null)
      {
        // If the new_o can be generated from the old one.
        // NOTE - We should never fail this since we're directly getting info from the
        //  occupation_conversion_policy map.
        if (o_manager.isValidConversion(new_o, entry.getKey()))
        {
          leftover -= pop.modifyOccupation(entry.getKey(), new_o, leftover);
        }
      }
      if (leftover < 1)
      {
        break;
      }
    }
    return n - leftover;
  }

  // Wheat a single FARMER harvests on this Tile in one tick
  private double getWheatPerFarmer()
  {
    if (!isValidHarvestTile(Occupation.FARMER))
    {
      return 0.0;
    }
    Map<Resource, Double> mock_wheat = o_manager.performHarvest(Occupation.FARMER, infrastructure, type);
    if (mock_wheat == null || mock_wheat.get(Resource.WHEAT) == null)
    {
      return 0.0;
    }
    return mock_wheat.get(Resource.WHEAT);
  }

  // Calculate how much food we can generate this tick given the existing
  // Farmers, Millers, and the pool of available laborers.
  //
  // If we don't have enough laborers to achieve the job, then other
  // things happen...
  //
  // Fills 'labor_assignment' with the number of laborers assigned to each
  // Occupation for us to harvest the best combination of resources, and
  // returns how much BREAD we expect to have this week with them.
  public double calculateFoodGeneration(Map<Occupation, Integer> labor_assignment)
  {
    Occupation MILLER = Occupation.MILLER;
    Occupation FARMER = Occupation.FARMER;
    // Food needed to feed everyone for the week (one a day each)
    int food_demand = pop.getBreadNeededPerWeek();
    int num_wheat = getResourceQuantity(Resource.WHEAT);
    // Bread and meat on hand (this week's hunt is already in)
    int num_bread = Food.total(this);
    // Worker pool. A LABORER only counts as LABORER_RATE of a worker.
    double farmers = getAvailable(FARMER);
    double millers = getAvailable(MILLER);
    int laborers = getAvailable(Occupation.LABORER);
    // 1 BREAD <= X WHEAT
    double wheat_per_bread = recipes.get(Resource.BREAD).get(Resource.WHEAT);
    double bread_per_miller = OccupationManager.getRecipeRatePerTick(Resource.BREAD, infrastructure);
    double wheat_per_farmer = getWheatPerFarmer();

    double expected_food = 0.0;
    // Loop until we find the correct arrangement of laborers
    while (true)
    {
      // Example:
      // 2 farmers, 2 millers, need 300 food, 50 wheat, 20 bread in stock
      // bread by millers = 2 * 77 = 154, bread by wheat = 50 + 2 * 115 = 280
      // 20 + min(154, 280) = 174 => need more millers
      double max_bread_by_millers = millers * bread_per_miller;
      double max_bread_by_wheat = (num_wheat + farmingStrength(farmers) * wheat_per_farmer) / wheat_per_bread;
      expected_food = num_bread + Math.min(max_bread_by_millers, max_bread_by_wheat);

      if (expected_food >= food_demand || laborers <= 0)
      {
        break;
      }
      // Determine if we need more millers or farmers.
      // Take from laborer pool.
      // Case 1 : More millers
      if (max_bread_by_millers < max_bread_by_wheat)
      {
        labor_assignment.put(MILLER, labor_assignment.get(MILLER) + 1);
        millers += o_manager.LABORER_RATE;
      }
      // Case 2 : More farmers
      else
      {
        labor_assignment.put(FARMER, labor_assignment.get(FARMER) + 1);
        farmers += o_manager.LABORER_RATE;
      }
      laborers -= 1;
    }
    return expected_food;
  }

  // Retrain workers so the Tile makes 'shortfall' more food a week.
  // The new workers go into whichever job adds the most food right now:
  //  - MILLER, if there's WHEAT that can't be milled in time
  //  - FARMER, worth less without a cleared field (see FIELDS)
  //  - HUNTER, worth what the land around still yields (see TileManager.hunt)
  //  Workers are taken from the policy's list of Occupations that may be
  //  retrained, in order. Each goes to the best of these they can switch to.
  private void retrainForFood(Policy policy, double shortfall, boolean urgent)
  {
    ArrayList<Occupation> from = policy.getOccFrom();
    if (from == null || shortfall <= 0.0)
    {
      return;
    }
    double bread_per_miller = OccupationManager.getRecipeRatePerTick(Resource.BREAD, infrastructure);
    double wheat_per_farmer = getWheatPerFarmer();
    double wheat_per_bread = recipes.get(Resource.BREAD).get(Resource.WHEAT);
    double farmers = pop.queryNumOfOccupation(Occupation.FARMER);
    double milling = pop.queryNumOfOccupation(Occupation.MILLER) * bread_per_miller;
    // WHEAT coming in each week: what's grown, plus a little of the stores
    //  (a stockpile isn't worth taking on millers for for good)
    double wheat = (getResourceQuantity(Resource.WHEAT) / (double)WHEAT_STORE_WEEKS
                    + farmingStrength(farmers) * wheat_per_farmer) / wheat_per_bread;

    // Food one more worker of each kind would add this week. Wheat isn't
    //  food until it's milled: a new farmer only adds their whole harvest if
    //  the millers have time to spare, otherwise farming is worth what a
    //  farmer and the share of a miller they need make together.
    double new_farmer_wheat = (farmingStrength(farmers + 1) - farmingStrength(farmers)) * wheat_per_farmer / wheat_per_bread;
    double spare_milling = Math.max(0.0, milling - wheat);
    Map<Occupation, Double> gains = new EnumMap<Occupation, Double>(Occupation.class);
    gains.put(Occupation.MILLER, (milling < wheat && bread_per_miller > 0.0) ? Math.min(bread_per_miller, wheat - milling) : 0.0);
    // With nobody milling at all, more wheat feeds no one until someone
    //  does: make a miller first
    gains.put(Occupation.FARMER, milling <= 0.0 ? 0.0
                                 : spare_milling >= new_farmer_wheat ? new_farmer_wheat
                                 : farmingWithMilling(new_farmer_wheat, bread_per_miller));
    gains.put(Occupation.HUNTER, hunt_yield);
    // Food lost by taking one worker away from each food job. A farmer
    //  leaving for a non-farming job also frees their share of a miller.
    double farmer_wheat = (farmingStrength(farmers) - farmingStrength(Math.max(0, farmers - 1))) * wheat_per_farmer / wheat_per_bread;
    double farmer_loss = farmingWithMilling(farmer_wheat, bread_per_miller);
    double miller_loss = Math.max(0.0, Math.min(wheat, milling) - Math.min(wheat, milling - bread_per_miller));

    double remaining = shortfall;
    for (Occupation o : from)
    {
      if (remaining <= 0.0) break;
      // Never take people who are in training (apprentices, project trainees)
      int available = getAvailable(o);
      if (available <= 0) continue;
      // A village's specialty (e.g. a quarry's miners) stays at it; their
      //  work is traded for food. Only hunger moves them.
      if (trade_jobs.contains(o) && !urgent) continue;
      double loss = o == Occupation.FARMER ? farmer_loss
                  : o == Occupation.MILLER ? miller_loss
                  : o == Occupation.HUNTER ? hunt_yield : 0.0;
      // A trade worker brings in food too: the bread their goods buy
      if (trade_jobs.contains(o)) loss = Math.max(loss, tradeValuePerWorker(o));
      // The best food job this worker can switch to. Only move them if it's
      //  clearly worth it, so villages don't swap farmers for hunters (or
      //  back) for nothing.
      Occupation best = null;
      double best_gain = 0.0;
      for (Map.Entry<Occupation, Double> g : gains.entrySet())
      {
        Occupation target = g.getKey();
        if (target == o || g.getValue() <= best_gain) continue;
        if (!OccupationManager.isValidConversion(target, o)) continue;
        double l = (o == Occupation.FARMER && target == Occupation.MILLER) ? farmer_wheat : loss;
        if (l >= g.getValue() * RETRAIN_GAIN_MARGIN) continue;
        best = target;
        best_gain = g.getValue();
      }
      if (best == null) continue;
      // Don't undo a recent move (e.g. millers made farmers last week, then
      //  farmers made millers this week) unless people are about to go hungry
      Long undone = last_food_move.get(best + ">" + o);
      if (!urgent && undone != null && Sim.getTick() - undone < RETRAIN_COOLDOWN_WEEKS) continue;
      int take = Math.min(available, (int)Math.ceil(remaining / best_gain));
      // Millers made farmers stop milling the wheat the new farmers grow:
      //  only move as many as still leaves enough millers for all the wheat
      if (o == Occupation.MILLER && best == Occupation.FARMER)
      {
        double spare = (milling - wheat) / (bread_per_miller + best_gain);
        take = Math.min(take, Math.max(0, (int)Math.floor(spare)));
      }
      // Farmers made into millers stop growing the wheat being milled: only
      //  move as many as gives the most bread (e.g. 2 farmers, no millers =>
      //  1 farmer and 1 miller)
      if (o == Occupation.FARMER && best == Occupation.MILLER)
      {
        take = Math.min(take, bestFarmersToMill(farmers, wheat * wheat_per_bread, milling, wheat_per_farmer, bread_per_miller));
      }
      int moved = take > 0 ? processOccupationOrder(o, best, take) : 0;
      if (moved > 0)
      {
        last_food_move.put(o + ">" + best, Sim.getTick());
        remaining -= moved * best_gain;
        System.out.println("INFO - " + coord + " retrained " + moved + " workers from " + o + " to " + best
          + " to cover " + (int)Math.ceil(shortfall) + " food");
      }
    }
  }

  // Move hunters whose catch has fallen well below what a farmer would
  //  grow on a free field back to farming (as many as there are free fields)
  private void rebalanceHunters()
  {
    int hunters = getAvailable(Occupation.HUNTER);
    if (hunters <= 0 || getFieldCapacity() == 0) return;
    double farmers = pop.queryNumOfOccupation(Occupation.FARMER);
    int free_fields = (int)Math.floor(fields - farmers);
    if (free_fields <= 0) return;
    double farmer_gain = farmingWithMilling(getWheatPerFarmer() / recipes.get(Resource.BREAD).get(Resource.WHEAT),
      OccupationManager.getRecipeRatePerTick(Resource.BREAD, infrastructure));
    if (hunt_yield >= farmer_gain * RETRAIN_GAIN_MARGIN) return;
    int moved = processOccupationOrder(Occupation.HUNTER, Occupation.FARMER, Math.min(hunters, free_fields));
    if (moved > 0)
    {
      System.out.println("INFO - " + coord + " " + moved + " hunters went back to farming (game is thin: "
        + String.format("%.1f", hunt_yield) + " meat a week each)");
    }
  }

  // Bread a week per worker from farming once milling is counted: a farmer
  //  growing 'wheat_as_bread' plus the part of a miller needed to mill it
  private static double farmingWithMilling(double wheat_as_bread, double bread_per_miller)
  {
    if (wheat_as_bread <= 0.0 || bread_per_miller <= 0.0) return 0.0;
    return 1.0 / (1.0 / wheat_as_bread + 1.0 / bread_per_miller);
  }

  // Millers kept beyond what the wheat needs, as headroom
  public static final double MILLING_HEADROOM = 1.15;

  // Once a year, workers with nothing to do move to where they're useful.
  //  Children take up their parents' trade, so over generations a village
  //  can end up with far more MILLERs than its wheat keeps busy (half the
  //  workforce, in a 110-year run), or more FARMERs than it has fields; the
  //  food retraining never fixes that because nobody is going hungry.
  //  - MILLERs beyond what the wheat needs (with MILLING_HEADROOM) become
  //    FARMERs if there are free fields, otherwise LABORERs
  //  - FARMERs beyond the fields, once the land is all cleared, become
  //    LABORERs (who help wherever they're needed: farming, milling,
  //    gathering, building crews, training into new trades)
  //  Trade jobs and people in training are left alone.
  // Workers in jobs that do nothing here become LABORERs, who can turn
  //  their hand to anything (farming, milling, hunting, building) straight
  //  away. Seen in a 247-year run: a village of 120 with 8 lumberjacks on
  //  grassland, 15 charcoal burners with no logs, and too few farmers. Food
  //  retraining only follows direct job changes, and none of those jobs
  //  could become a food job directly, so it starved out.
  //  Idle means:
  //  - a harvesting job whose land here can't be worked (LUMBERJACKs on
  //    grassland), or
  //  - a crafting job with no orders whose usual product the village has
  //    plenty of (DEFAULT_STOCK), or whose materials it doesn't have
  //  - PEASANTs and HIRELINGs, who don't produce anything
  //  One of each crafter is kept so projects still have a maker. Trade jobs,
  //  MILLERs and FARMERs (see rebalanceIdleWorkers) are left alone.
  //  Returns how many were moved.
  // Jobs that grow and make nothing: when food runs short, some of them
  //  pitch in (see releaseServiceWorkers)
  public static final Occupation[] SERVICE_JOBS = {
    Occupation.CLERIC, Occupation.PRIEST, Occupation.MERCHANT, Occupation.LAW_ENFORCEMENT,
    Occupation.ADVENTURER, Occupation.NOBLE, Occupation.POLITICIAN };
  // Bread a week one freed worker is counted on for, once retrained
  public static final double FOOD_PER_FREED_WORKER = 15.0;

  // Food is short by 'shortfall' a week: enough service workers (priests,
  //  merchants, law enforcement...) to make it up become LABORERs, who can
  //  then be retrained to farm or mill. One of each job stays. Seen in a
  //  run: a village of 190 adults with 39 merchants and 52 law enforcement
  //  ran its bread down for a year and starved, since none of them could be
  //  retrained for food. Returns how many were moved.
  private int releaseServiceWorkers(double shortfall)
  {
    int want = (int)Math.ceil(shortfall / FOOD_PER_FREED_WORKER);
    if (want <= 0) return 0;
    int spare = 0;
    for (Occupation o : SERVICE_JOBS)
    {
      if (trade_jobs.contains(o)) continue;
      spare += Math.max(0, Math.min(getAvailable(o), pop.queryNumOfOccupation(o) - 1));
    }
    if (spare <= 0) return 0;
    int moved = 0;
    ArrayList<String> moves = new ArrayList<String>();
    for (Occupation o : SERVICE_JOBS)
    {
      if (trade_jobs.contains(o) || moved >= want) continue;
      int can = Math.max(0, Math.min(getAvailable(o), pop.queryNumOfOccupation(o) - 1));
      int n = Math.min(can, (int)Math.ceil((double)want * can / spare));
      n = Math.min(n, want - moved);
      int k = n > 0 ? pop.modifyOccupation(o, Occupation.LABORER, n) : 0;
      if (k > 0)
      {
        moves.add(k + " " + o);
        moved += k;
      }
    }
    if (!moves.isEmpty())
    {
      System.out.println("INFO - " + coord + " food running short: service workers pitch in as LABORERs: "
        + String.join(", ", moves));
      events.add("food running short: " + String.join(", ", moves) + " became LABORERs to help with food");
    }
    return moved;
  }

  private int releaseIdleWorkers(String when)
  {
    ArrayList<String> moves = new ArrayList<String>();
    int moved = 0;
    for (Occupation o : Occupation.values())
    {
      if (o == Occupation.FARMER || o == Occupation.MILLER || o == Occupation.LABORER) continue;
      if (trade_jobs.contains(o)) continue;
      int free = getAvailable(o);
      if (free <= 0) continue;
      int keep = 0;
      boolean idle = false;
      // PEASANTs and HIRELINGs produce nothing themselves (a HIRELING is
      //  usually a step on the way to SCOUT or GUARD; those in training
      //  aren't counted as free)
      if (o == Occupation.PEASANT || o == Occupation.HIRELING)
      {
        idle = true;
      }
      else if (OccupationManager.base_harvest_rates.containsKey(o))
      {
        idle = !isValidHarvestTile(o);
      }
      else if (OccupationManager.process_policy.containsKey(o))
      {
        keep = 1;
        boolean ordered = false;
        for (Map.Entry<Recipe, Integer> order : production_orders.entrySet())
        {
          if (order.getKey().maker == o && order.getValue() > 0) ordered = true;
        }
        Recipe usual = Recipe.defaultFor(o);
        if (!ordered && usual != null && !Food.isFood(usual.product))
        {
          boolean plenty = unreserved(usual.product) >= DEFAULT_STOCK;
          boolean no_materials = false;
          for (Map.Entry<Resource, Double> in : usual.inputs.entrySet())
          {
            if (getResourceQuantity(in.getKey()) - keepForUpkeep(in.getKey()) < in.getValue() * usual.batchSize())
            {
              no_materials = true;
            }
          }
          idle = plenty || no_materials;
        }
      }
      int n = idle ? Math.min(free, pop.queryNumOfOccupation(o) - keep) : 0;
      if (n > 0)
      {
        int k = pop.modifyOccupation(o, Occupation.LABORER, n);
        if (k > 0)
        {
          moves.add(k + " " + o);
          moved += k;
        }
      }
    }
    if (!moves.isEmpty())
    {
      System.out.println("INFO - " + coord + " " + when + ": workers with nothing to do became LABORERs: "
        + String.join(", ", moves));
      events.add("put idle workers to use (" + when + "): " + String.join(", ", moves) + " became LABORERs");
    }
    return moved;
  }

  private void rebalanceIdleWorkers()
  {
    releaseIdleWorkers("end of year");
    double bread_per_miller = OccupationManager.getRecipeRatePerTick(Resource.BREAD, infrastructure);
    double wheat_per_bread = recipes.get(Resource.BREAD).get(Resource.WHEAT);
    double wheat_per_farmer = getWheatPerFarmer();
    if (bread_per_miller <= 0.0) return;
    int farmers = pop.queryNumOfOccupation(Occupation.FARMER);
    ArrayList<String> moves = new ArrayList<String>();

    // Millers: enough for this year's harvest and a share of the stores
    if (!trade_jobs.contains(Occupation.MILLER))
    {
      int millers = pop.queryNumOfOccupation(Occupation.MILLER);
      int movable = getAvailable(Occupation.MILLER);
      int free_fields = getFieldCapacity() > 0 ? (int)Math.floor(fields) - farmers
                      : (wheat_per_farmer > 0.0 ? movable : 0);
      // Millers 'f' more farmers' wheat would keep busy
      final int farmers_now = farmers;
      java.util.function.IntUnaryOperator needed = f -> Math.max(1, (int)Math.ceil(
        (farmingStrength(farmers_now + f) * wheat_per_farmer + getResourceQuantity(Resource.WHEAT) / (double)WHEAT_STORE_WEEKS)
        / wheat_per_bread * MILLING_HEADROOM / bread_per_miller));
      // As many to the free fields as still leaves enough millers for the
      //  extra wheat they grow; the rest with nothing to mill go laboring
      int to_farm = Math.max(0, Math.min(movable, free_fields));
      while (to_farm > 0 && millers - to_farm < needed.applyAsInt(to_farm)) to_farm--;
      int to_labor = Math.max(0, Math.min(movable - to_farm, millers - to_farm - needed.applyAsInt(to_farm)));
      if (to_farm + to_labor > 0)
      {
        if (to_farm > 0 && processOccupationOrder(Occupation.MILLER, Occupation.FARMER, to_farm) > 0)
        {
          moves.add(to_farm + " MILLER to FARMER");
          farmers += to_farm;
        }
        if (to_labor > 0 && processOccupationOrder(Occupation.MILLER, Occupation.LABORER, to_labor) > 0)
        {
          moves.add(to_labor + " MILLER to LABORER");
        }
      }
    }

    // Farmers: more than the fields, and no land left to clear
    if (!trade_jobs.contains(Occupation.FARMER) && getFieldCapacity() > 0 && fields >= getFieldCapacity() - 0.5)
    {
      int spare = Math.min(getAvailable(Occupation.FARMER), farmers - (int)Math.ceil(fields));
      if (spare > 0 && processOccupationOrder(Occupation.FARMER, Occupation.LABORER, spare) > 0)
      {
        moves.add(spare + " FARMER to LABORER");
      }
    }
    if (!moves.isEmpty())
    {
      System.out.println("INFO - " + coord + " end of year: moved workers with nothing to do: " + String.join(", ", moves));
      events.add("put idle workers to use: " + String.join(", ", moves));
    }
  }

  // How many of 'farmers' to make millers for the most bread a week, given
  //  'wheat' coming in, current 'milling', and each worker's rates
  private int bestFarmersToMill(double farmers, double wheat, double milling, double wheat_per_farmer,
                                double bread_per_miller)
  {
    int best = 0;
    double best_bread = Math.min(wheat, milling);
    for (int k = 1; k <= farmers; k++)
    {
      double grown = wheat - (farmingStrength(farmers) - farmingStrength(farmers - k)) * wheat_per_farmer;
      double bread = Math.min(Math.max(0.0, grown), milling + k * bread_per_miller);
      if (bread > best_bread + 1e-9)
      {
        best = k;
        best_bread = bread;
      }
    }
    return best;
  }

  // A food worker is only moved to another food job if they'd add at least
  //  1 / RETRAIN_GAIN_MARGIN times what they make now
  public static final double RETRAIN_GAIN_MARGIN = 0.75;

  // Advance this Tile by one tick (one week).
  //
  // 1. Determine if we have enough food or will produce enough on top
  //  - if (millers + farmers) are enough, move on
  //  - if (millers + farmers + laborers) are enough, move on
  //  - Regardless, post the Demand of wheat/bread
  // 2. Harvest resources
  // 3. If we still need food:
  //  - if (stateless), start changing occupancy
  //  - else (state):
  //   - if (can convert?), start changing occupancy
  //   - else (cannot convert), let State take care of Demand
  //
  public void update(Policy policy)
  {
    if (policy == null)
    {
      System.out.println("ERROR - No policy provided!");
      return;
    }
    beginWeek(policy);
    // [3] Harvest, trade, craft; clear fields for farmers who lack one
    harvest_resources(week_labor);
    clearFields();
    // [4] Eat: one a day each, MEAT first (it spoils fastest), then BREAD.
    //  Anyone who gets no food all week starves to death (see
    //  Population.starve).
    int bread_needed = pop.getBreadNeededPerWeek();
    int consumed_food = pop.getPopulation() > 0 ? getMarket().feed(marketPlace(), bread_needed)
                                                : Food.eat(this, bread_needed);
    finishWeek(policy, consumed_food);
  }

  // Set by TileManager for a tile in a Settlement before beginWeek: this
  //  tile's share of the settlement's food shortfall (0 when the
  //  settlement as a whole makes enough), and whether the settlement can't
  //  even cover this week
  private transient double group_shortfall = 0.0;
  private transient boolean group_urgent = false;
  // Laborers put on farming and milling this week
  private transient Map<Occupation, Integer> week_labor;

  public void setGroupFood(double shortfall, boolean urgent)
  {
    group_shortfall = shortfall;
    group_urgent = urgent;
  }

  // What this tile's farms and mills make this week (not counting what's
  //  stored), what it aims to make, and what its people eat: { production,
  //  target, needed }. Changes nothing.
  public double[] foodOutlook()
  {
    Map<Occupation, Integer> labor = new Hashtable<Occupation, Integer>();
    labor.put(Occupation.FARMER, 0);
    labor.put(Occupation.MILLER, 0);
    double expected = calculateFoodGeneration(labor);
    int needed = pop.getBreadNeededPerWeek();
    double production = expected - Food.total(this);
    double target = (needed + food_exports_per_week) * (1.0 + FOOD_SURPLUS);
    return new double[] { production, target, needed };
  }

  // The start of the week, before anything is harvested: assign laborers,
  //  and retrain workers if food is going to run short
  public void beginWeek(Policy policy)
  {
    // Degrade the roads. 'road_decay_per_year' of the wear remains after a year.
    pop_traveled *= Sim.decayPerTick(road_decay_per_year);
    if (pop_traveled < 1)
    {
      pop_traveled = 1;
    }
    // [1] Assign laborers, and work out how much food we expect to have
    week_labor = new Hashtable<Occupation, Integer>();
    week_labor.put(Occupation.FARMER, 0);
    week_labor.put(Occupation.MILLER, 0);
    int bread_needed = pop.getBreadNeededPerWeek();
    int food_in_stock = Food.total(this);
    double expected_bread = calculateFoodGeneration(week_labor);
    // What this week's work makes, not counting what's already stored (this
    //  week's hunt counts as work)
    double production = expected_bread - food_in_stock + getResourceQuantity(Resource.MEAT);
    laborers_on_food = 0;
    for (int n : week_labor.values()) laborers_on_food += n;

    // [2] Expecting to run short? Retrain workers into FARMERs or MILLERs now,
    //  before the harvest, so they work this week and nobody has to starve
    //  first. Only if the Tile may change Occupations on its own (it has no
    //  State, or its State hasn't locked Occupations).
    boolean may_retrain = !policy.hasState() || !policy.getLockOccupation();
    // Villages aim to MAKE a FOOD_SURPLUS more than they eat each week, so
    //  there's food to spare for growth and projects (e.g. an expedition's
    //  supplies). A stockpile doesn't count: food spoils, so a village living
    //  off its stores would slowly run down. They also retrain at once if
    //  even the stores won't cover this week.
    // Food it sells to other settlements counts too (a running average of
    //  recent weeks), so a farming village grows enough for its customers
    food_exports_per_week = (1.0 - EXPORT_AVERAGE_WEIGHT) * food_exports_per_week
                          + EXPORT_AVERAGE_WEIGHT * food_sold_this_week;
    food_sold_this_week = 0;
    double food_target = (bread_needed + food_exports_per_week) * (1.0 + FOOD_SURPLUS);
    // A tile in a Settlement goes by the settlement's food: its farm tiles
    //  feed its town, so a tile only retrains when the whole is short
    double shortfall;
    boolean urgent;
    boolean running_short;
    if (settlement == null)
    {
      urgent = expected_bread < bread_needed;
      running_short = expected_bread < bread_needed + bread_needed * FOOD_SURPLUS;
      shortfall = (production < food_target || urgent)
                ? Math.max(food_target - production, bread_needed - expected_bread) : 0.0;
    }
    else
    {
      urgent = group_urgent;
      shortfall = group_shortfall;
      running_short = shortfall > 0.0;
    }
    // About to go hungry: anyone whose job does nothing here pitches in
    if (may_retrain && running_short)
    {
      releaseIdleWorkers("food running short");
      if (shortfall > 0.0) releaseServiceWorkers(shortfall);
    }
    if (may_retrain && shortfall > 0.0)
    {
      retrainForFood(policy, shortfall, urgent);
    }

    // [2.1] Hunters who barely catch anything any more go back to farming
    //  if there are free fields (a farmer would make more)
    if (may_retrain)
    {
      rebalanceHunters();
      // Last week of the year: workers with nothing to do find work
      if (Sim.getWeekOfYear() == Sim.WEEKS_PER_YEAR - 1)
      {
        rebalanceIdleWorkers();
      }
    }
  }

  // The end of the week, once 'consumed_food' has been eaten here
  public void finishWeek(Policy policy, int consumed_food)
  {
    int bread_needed = pop.getBreadNeededPerWeek();
    starved_last_tick = pop.starve(consumed_food);
    avg_food_grown = (1.0 - FOOD_AVERAGE_WEIGHT) * avg_food_grown + FOOD_AVERAGE_WEIGHT * food_grown;
    avg_food_eaten = (1.0 - FOOD_AVERAGE_WEIGHT) * avg_food_eaten + FOOD_AVERAGE_WEIGHT * consumed_food;
    food_grown = 0;

    // Trainees spent this week training (they didn't work, but ate). Steps
    //  that are done convert now, so new workers start next week.
    progressTraining();

    // Still short: tell whoever can help by posting Demands
    if (consumed_food < bread_needed)
    {
      int food_demand = bread_needed - consumed_food;
      System.out.println("WARNING - " + coord + " was short " + food_demand + " food"
        + (starved_last_tick > 0 ? ", " + starved_last_tick + " starved" : ""));
      if (policy.getGenerateDemands())
      {
        // TODO - Make accurate numbers
        policy.addDemand(new Demand(Resource.BREAD, food_demand));
        policy.addDemand(new Demand(Resource.WHEAT, food_demand));
      }
    }
    // [5] Update population and collect taxes. This is also where people
    //  are born, die of old age or sickness, and grow up (Demographics).
    addResource(Resource.CP, pop.update(policy.getTaxRate(), infrastructure));
    // Young adults whose parents have a skilled trade start an
    //  apprenticeship in it (they're LABORERs until it's done)
    for (Map.Entry<Occupation, Integer> a : pop.drainApprentices().entrySet())
    {
      startTraining("Apprenticeship", Occupation.LABORER, Arrays.asList(a.getKey()), a.getValue(), true);
    }

    // [6] Upkeep and building up infrastructure are handled by TileManager
    //  (payUpkeep, and construction Projects), since both reach out to the
    //  land around the Tile.

    // [8] What's left of the food spoils a little (everyone's share of it
    //  alike); wild game breeds; loose logs and stone build up again. A
    //  Settlement does this once for its shared stores (see
    //  TileManager.updateSettlement).
    if (settlement == null)
    {
      spoilStores(this, getMarket());
      if (pop.getPopulation() > 0) getMarket().endWeek(this);
      regrowMaterials();
    }
    regrowGame();

    // NOTE - Adventurers no longer wander off on their own each week.
    //  Exploration and founding new settlements is done by Expeditions
    //  (see Expedition.java), launched from a settlement.
  }

  // A week of spoilage for the food in 'shop''s stores (for a settlement,
  //  any of its tiles), everyone's share in 'm' shrinking alike
  public static void spoilStores(Tile shop, Market m)
  {
    Map<Resource, Integer> before = new EnumMap<Resource, Integer>(Resource.class);
    for (Resource r : Food.SPOILAGE_PER_WEEK.keySet()) before.put(r, shop.getResourceQuantity(r));
    Food.spoil(shop);
    for (Map.Entry<Resource, Integer> b : before.entrySet())
    {
      if (b.getValue() > 0) m.scale(b.getKey(), (double)shop.getResourceQuantity(b.getKey()) / b.getValue());
    }
  }

  // To update the Tile we perform the following
  // 1. Update population based on tax rate and infrastructure
  // 2. Update the infrastructure and/or pay for maintenance
  public void update()
  {
    update(tile_policy);
  }

  // Just test stuff
  public static void main(String[] args)
  {
    int passes = 0;
    Coordinate c = new Coordinate(1,1);
    Tile tile = new Tile(Tile.TileType.FOREST, c);
    System.out.println(tile.getTravelTime());
    // System.out.println(tile.getCostOfUpgrade());
    // Tile update with population
    Population p = tile.getPopulation();
    p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 1000);
    p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK), 100);
    p.pushCreature(new Creature(Creature.Race.DWARF, Occupation.MINER), 50);
    // p.printPopulation();
    tile.setTaxRate(0.1);
    tile.update();
    // tile.printTile();

    // Welsh Piper Population Generation
    // tile = new Tile(Tile.TileType.FOREST, c);
    // Population wp = new Population(412);
    // tile.getPopulation().absorbPopulation(wp);
    // // wp.printPopulation();
    // // p = wp;
    // // p.absorbPopulation(wp);
    // // tile.printTile();
    // tile.setAutoUpgrade(true);
    // tile.addResource(Resource.CP, 5000);
    // tile.printTile();

    // for (int i = 0; i < 2; i++)
    // {
    //   tile.update();
    // }
    // tile.printTile();

    // Test Harvesting
    System.out.println("===== BEGIN HARVEST TEST =====");
    tile = new Tile(Tile.TileType.FOREST, c);
    Population wp = new Population(0);
    // Start off with basic producers
    wp.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.WOODCRAFTER), 1);
    wp.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 2);
    wp.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.ARMORER), 2);
    wp.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 2);
    // wp.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.WOODCRAFTER), 2);
    wp.printPopulation();
    // Absorb the population into the tile
    tile.getPopulation().absorbPopulation(wp);
    tile.setAutoUpgrade(true);
    tile.addResource(Resource.CP, 5000);
    // tile.addResource(Resource.FIBERS, 1000);
    // tile.addResource(Resource.METAL, 1000);
    // tile.addResource(Resource.CHARCOAL, 1000);
    tile.printTile();

    System.out.println("Adding policy Occupations");
    tile.getPolicy().getOccFrom().add(Occupation.ARMORER);
    tile.getPolicy().getOccFrom().add(Occupation.WOODCRAFTER);

    tile.update();
    tile.printTile();
    // System.out.println("Adding policy Occupations");
    // tile.getPolicy().getOccFrom().add(Occupation.ARMORER);
    // tile.getPolicy().getOccFrom().add(Occupation.WOODCRAFTER);
    // Farmer being added in this update
    tile.update();
    tile.printTile();

    tile.update();
    tile.printTile();

    // for (int i = 0; i < 1; i++)
    // {
    //   System.out.println("UPDATING...");
    //   tile.update();
    //   System.out.println("PRINTING...");
    //   tile.printTile();
    // }
    // tile.addResource(Resource.CHARCOAL, 1000);
    // tile.update();
    // tile.printTile();
    // System.out.println(tile.getTravelTime());
    // tile.migrate(5900);
    // System.out.println(tile.getTravelTime());

    System.out.println("TESTS PASSED : [" + passes + "/3]");
  }
}
