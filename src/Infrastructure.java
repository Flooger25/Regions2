import java.util.*;

// What a Tile's infrastructure level takes to build, to keep up, and how many
//  people it can hold.
//
// Building: each level is a project (see Project, Kind.INFRASTRUCTURE) that
//  needs MATERIALS (used up when it's finished) and LABOR (worker-weeks of a
//  construction crew). Villages start one on their own when they can.
//
// The ring rule: a Tile can only be built up to level L if each of its 4
//  side neighbours is already at L - 1 or more, so settlements grow outward
//  instead of one tile racing ahead. Sea and the map edge don't count.
//
// Population caps: a Tile holds at most POP_CAP people for its level. Those
//  over it move to a neighbouring Tile (see TileManager.overflow), which is
//  what spreads a settlement out and lets its centre grow.
//
// Upkeep: each level needs workers' time every week and, from level 2,
//  materials every year. Unpaid upkeep builds up disrepair, and half a year
//  of it costs a level.
public class Infrastructure
{
  public static final int MAX_LEVEL = 10;

  // People a Tile can hold at each level (index = level). Level 10 is a
  //  metropolis's core square kilometre.
  public static final int[] POP_CAP = {60, 150, 300, 600, 1200, 2500, 5000, 10000, 20000, 40000, 80000};

  // Worker-weeks of construction to reach each level (index = level)
  public static final int[] LABOR = {0, 40, 120, 300, 800, 2000, 4000, 8000, 16000, 32000, 64000};

  // Weeks of unpaid upkeep before a level is lost
  public static final double DISREPAIR_WEEKS = 26.0;

  // Materials used up to reach each level. Levels 1-2 use what a young
  //  village can gather or make itself; copper (trade, taxes) comes in at 3.
  private static final Map<Integer, Map<Resource, Integer>> MATERIALS = new HashMap<Integer, Map<Resource, Integer>>();
  // Materials used up keeping each level going, per year
  private static final Map<Integer, Map<Resource, Integer>> UPKEEP = new HashMap<Integer, Map<Resource, Integer>>();
  static
  {
    // 1 - Homesteads: huts, a granary, cleared paths
    MATERIALS.put(1, materials(Resource.LOGS, 20, Resource.STONE, 20));
    // 2 - Village: a mill, barns, a well
    MATERIALS.put(2, materials(Resource.LUMBER, 150, Resource.STONE, 100, Resource.TOOLS, 10));
    // 3 - Market village: a market square, workshops
    MATERIALS.put(3, materials(Resource.LUMBER, 400, Resource.BRICK, 200, Resource.TOOLS, 30, Resource.CP, 500));
    // 4 - Town: stone buildings, a palisade
    MATERIALS.put(4, materials(Resource.LUMBER, 800, Resource.BRICK, 1000, Resource.TOOLS, 80, Resource.CP, 3000));
    // 5-10: walls, paved roads, guild halls... each level about twice the last
    for (int level = 5; level <= MAX_LEVEL; level++)
    {
      Map<Resource, Integer> m = new EnumMap<Resource, Integer>(Resource.class);
      for (Map.Entry<Resource, Integer> e : MATERIALS.get(level - 1).entrySet())
      {
        m.put(e.getKey(), e.getValue() * 2);
      }
      MATERIALS.put(level, Collections.unmodifiableMap(m));
    }

    UPKEEP.put(1, materials());
    UPKEEP.put(2, materials(Resource.LOGS, 4, Resource.STONE, 10));
    UPKEEP.put(3, materials(Resource.LOGS, 10, Resource.STONE, 40));
    UPKEEP.put(4, materials(Resource.LUMBER, 200, Resource.BRICK, 150, Resource.TOOLS, 10));
    for (int level = 5; level <= MAX_LEVEL; level++)
    {
      Map<Resource, Integer> m = new EnumMap<Resource, Integer>(Resource.class);
      for (Map.Entry<Resource, Integer> e : UPKEEP.get(level - 1).entrySet())
      {
        m.put(e.getKey(), e.getValue() * 2);
      }
      UPKEEP.put(level, Collections.unmodifiableMap(m));
    }
  }

  private static Map<Resource, Integer> materials(Object... pairs)
  {
    Map<Resource, Integer> m = new EnumMap<Resource, Integer>(Resource.class);
    for (int i = 0; i < pairs.length; i += 2)
    {
      m.put((Resource)pairs[i], (Integer)pairs[i + 1]);
    }
    return Collections.unmodifiableMap(m);
  }

  // Materials used up building up to 'level'
  public static Map<Resource, Integer> materials(int level)
  {
    Map<Resource, Integer> m = MATERIALS.get(level);
    return m == null ? Collections.<Resource, Integer>emptyMap() : m;
  }

  // Worker-weeks of construction to reach 'level'
  public static int labor(int level)
  {
    return (level < 0 || level > MAX_LEVEL) ? 0 : LABOR[level];
  }

  // People a Tile at 'level' can hold
  public static int popCap(int level)
  {
    return POP_CAP[Math.max(0, Math.min(MAX_LEVEL, level))];
  }

  // Materials a year to keep 'level' going
  public static Map<Resource, Integer> upkeepPerYear(int level)
  {
    Map<Resource, Integer> m = UPKEEP.get(level);
    return m == null ? Collections.<Resource, Integer>emptyMap() : m;
  }

  // Workers kept busy each week maintaining 'level' (repairs, cleaning,
  //  watch): a quarter of a worker at level 1, 25 at level 10
  public static double upkeepLaborPerWeek(int level)
  {
    return level <= 0 ? 0.0 : 0.25 * level * level;
  }

  // The 4 side neighbours that count for the ring rule (on the map, not sea)
  public static List<Coordinate> ringNeighbours(TileManager tm, Coordinate c)
  {
    List<Coordinate> out = new ArrayList<Coordinate>();
    int[][] sides = {{0, -1}, {0, 1}, {1, 0}, {-1, 0}};
    for (int[] d : sides)
    {
      Coordinate n = tm.getCoordinate(c.x + d[0], c.y + d[1]);
      if (n == null) continue;
      if (tm.getTile(n).getTileType() == Tile.TileType.SEA) continue;
      out.add(n);
    }
    return out;
  }

  // Whether the ring rule lets the Tile at 'c' be built up to 'level'
  public static boolean ringAllows(TileManager tm, Coordinate c, int level)
  {
    return ringBlockers(tm, c, level).isEmpty();
  }

  // Neighbours still below 'level' - 1, which stop 'c' reaching 'level'
  public static List<Coordinate> ringBlockers(TileManager tm, Coordinate c, int level)
  {
    List<Coordinate> out = new ArrayList<Coordinate>();
    for (Coordinate n : ringNeighbours(tm, c))
    {
      if (tm.getTile(n).getInfrastructureLevel() < level - 1) out.add(n);
    }
    return out;
  }
}
