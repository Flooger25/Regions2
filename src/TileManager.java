import java.util.*;
import java.io.File;
import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

public class TileManager implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  public static final Double hypotenuse = 1.4142135623730951;
  private int width;
  private int height;
  // Integers => Coordinates
  private Coordinate[][] coordinates;
  private Map<Coordinate, Tile> map;
  private Map<Coordinate, State> states;
  // Coordinates => Paths on Coordinate
  private Map<Coordinate, ArrayList<Path>> paths;

  // Track maximum population seen in one update. Used for
  //  printing population density in Panel.java
  public int max_population = 0;

  public TileManager(int width, int height)
  {
    this.width = width;
    this.height = height;

    this.coordinates = new Coordinate[width][height];
    this.map = new Hashtable<Coordinate, Tile>();
    this.states = new Hashtable<Coordinate, State>();
    this.paths = new Hashtable<Coordinate, ArrayList<Path>>();

    initialize_map();
    map_neighbors();
  }

  public TileManager(int width, int height, String map_image)
  {
    this.width = width;
    this.height = height;

    this.coordinates = new Coordinate[width][height];
    this.map = new Hashtable<Coordinate, Tile>();
    this.states = new Hashtable<Coordinate, State>();
    this.paths = new Hashtable<Coordinate, ArrayList<Path>>();

    initialize_map(map_image);
    map_neighbors();
    placeStartingSettlements();
    regroup();
  }

  // A map built from a grid of terrain, terrain[x][y]. No starting
  //  settlements. Mostly for tests.
  public TileManager(Tile.TileType[][] terrain)
  {
    this.width = terrain.length;
    this.height = terrain[0].length;

    this.coordinates = new Coordinate[width][height];
    this.map = new Hashtable<Coordinate, Tile>();
    this.states = new Hashtable<Coordinate, State>();
    this.paths = new Hashtable<Coordinate, ArrayList<Path>>();

    for (int i = 0; i < width; i++)
    {
      for (int j = 0; j < height; j++)
      {
        Coordinate c = new Coordinate(i, j);
        coordinates[i][j] = c;
        paths.put(c, new ArrayList<Path>());
        map.put(c, new Tile(terrain[i][j], c));
      }
    }
    map_neighbors();
  }

  public int getWidth()
  {
    return width;
  }

  public int getHeight()
  {
    return height;
  }

  // Create a randomized canvas
  private void initialize_map()
  {
    Random rand = Sim.rng;
    for (int i = 0; i < width; i++)
    {
      for (int j = 0; j < height; j++)
      {
        Coordinate c = new Coordinate(i, j);
        coordinates[i][j] = c;
        paths.put(c, new ArrayList<Path>());
        if (rand.nextInt(100) < 60)
        {
          map.put(c, new Tile(Tile.TileType.SEA, c));
        }
        else if (rand.nextInt(100) < 90)
        {
          map.put(c, new Tile(Tile.TileType.GRASSLAND, c));
        }
        else
        {
          map.put(c, new Tile(Tile.TileType.MOUNTAIN, c));
        }
      }
    }
  }

  private void initialize_map(String map_image)
  {
    File f = new File(map_image);
    BufferedImage img;
    if (!f.isFile())
    {
      throw new IllegalArgumentException("Map image not found: " + f.getAbsolutePath()
        + " (paths are relative to the folder you launch from; run run.bat from the Regions2 folder)");
    }

    try
    {
      img = ImageIO.read(f);
      for (int i = 0; i < width; i++)
      {
        for (int j = 0; j < height; j++)
        {
          Coordinate c = new Coordinate(i, j);
          coordinates[i][j] = c;
          paths.put(c, new ArrayList<Path>());
          // Retrieving contents of a pixel
          int pixel = img.getRGB(i, j);
          // Creating a Color object from pixel value
          Color color = new Color(pixel, true);
          // Create new tile based off colors
          map.put(c, new Tile(color, c));
        }
      }
    }
    catch (Exception e)
    {
      e.printStackTrace();
    }
  }

  // How far apart, in tiles, the starting settlements are placed
  public static final int starting_settlement_spacing = 20;
  // How far off 'starting_settlement_spacing' the second settlement may be
  public static final int starting_settlement_slack = 2;

  // Coordinates of the starting settlements, in the order they were placed
  private ArrayList<Coordinate> starting_settlements = new ArrayList<Coordinate>();

  public ArrayList<Coordinate> getStartingSettlements()
  {
    return starting_settlements;
  }

  // TODO - Replace with real settlements. For now: two farming villages
  //  about 'starting_settlement_spacing' tiles apart.
  // 1. The first goes on a random GRASSLAND tile (FARMERs can only grow WHEAT
  //    on grassland). Falls back to any land if there is no grassland.
  // 2. The second goes on a random tile of the same kind that is
  //    spacing +/- slack tiles away. If the map is too small for that, the
  //    tile whose distance is closest to the spacing is used.
  // Uses Sim.rng, so the same seed gives the same starting tiles.
  private void placeStartingSettlements()
  {
    ArrayList<Coordinate> candidates = new ArrayList<Coordinate>();
    for (int i = 0; i < width; i++)
    {
      for (int j = 0; j < height; j++)
      {
        if (map.get(coordinates[i][j]).getTileType() == Tile.TileType.GRASSLAND)
        {
          candidates.add(coordinates[i][j]);
        }
      }
    }
    if (candidates.isEmpty())
    {
      for (int i = 0; i < width; i++)
      {
        for (int j = 0; j < height; j++)
        {
          if (map.get(coordinates[i][j]).getTileType() != Tile.TileType.SEA)
          {
            candidates.add(coordinates[i][j]);
          }
        }
      }
    }
    if (candidates.isEmpty())
    {
      System.out.println("WARNING - No land on the map, no starting settlements placed");
      return;
    }

    Random rand = Sim.rng;
    Coordinate first = candidates.get(rand.nextInt(candidates.size()));

    // Tiles at about the right distance from the first settlement
    ArrayList<Coordinate> in_range = new ArrayList<Coordinate>();
    Coordinate closest = null;
    double closest_error = Double.MAX_VALUE;
    for (Coordinate c : candidates)
    {
      if (c == first) continue;
      double error = Math.abs(first.distance(c) - starting_settlement_spacing);
      if (error <= starting_settlement_slack)
      {
        in_range.add(c);
      }
      if (error < closest_error)
      {
        closest_error = error;
        closest = c;
      }
    }
    Coordinate second = in_range.isEmpty() ? closest : in_range.get(rand.nextInt(in_range.size()));

    addStartingSettlement(first);
    if (second != null)
    {
      addStartingSettlement(second);
      System.out.println(String.format("INFO - Starting settlements at %s and %s, %.1f tiles apart",
        first, second, first.distance(second)));
    }
  }

  // Cleared fields a starting settlement begins with (room for its 44
  //  farmers to grow)
  public static final int STARTING_FIELDS = 60;

  // Weeks of BREAD a starting settlement begins with
  public static final int STARTING_BREAD_WEEKS = 4;

  // Children per adult in a starting village (Statistics.xlsx: ~20.8% of
  //  people are 0-13, i.e. about 0.26 children per adult)
  public static final double STARTING_CHILDREN_PER_ADULT = 20.8 / 79.2;

  // A starting farming village of 110 adults and their children that can
  //  feed itself:
  //  - 44 FARMERs and 14 MILLERs feed ~140 at infrastructure 1
  //  - 52 LABORERs help farm or mill when food runs short, gather, and can
  //    be trained into anything else the village needs
  //  - ~29 children, who follow their parents' trades when they grow up
  //  - STARTING_BREAD_WEEKS of BREAD to get through the first weeks
  private void addStartingSettlement(Coordinate c)
  {
    Tile t = map.get(c);
    Population pop = t.getPopulation();
    pop.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.FARMER), 44);
    pop.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.MILLER), 14);
    pop.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), 52);
    addStartingChildren(pop, (int)Math.round(pop.getAdultCount() * STARTING_CHILDREN_PER_ADULT));
    // An established village: its fields are already cleared
    t.setFields(STARTING_FIELDS);
    t.addResource(Resource.BREAD, t.getPopulation().getBreadNeededPerWeek() * STARTING_BREAD_WEEKS);
    // An established village is already at infrastructure 1, and builds on
    //  from there by itself
    t.setInfrastructureLevel(1);
    t.setAutoUpgrade(true);
    t.setAutoExpeditions(true);
    t.addResource(Resource.CP, 1000);
    t.addResource(Resource.LUMBER, 100);
    starting_settlements.add(c);
    addSettlement(c);
  }

  // Give 'pop' 'n' children of every age 0-13, half boys and half girls,
  //  following their parents' occupations in proportion
  private static void addStartingChildren(Population pop, int n)
  {
    Map<Occupation, Integer> jobs = new EnumMap<Occupation, Integer>(Occupation.class);
    int adults = 0;
    for (Map.Entry<Creature, Integer> e : pop.getCreatureList().entrySet())
    {
      jobs.merge(e.getKey().getOccupation(), e.getValue(), Integer::sum);
      adults += e.getValue();
    }
    Map<Occupation, int[][]> kids = new EnumMap<Occupation, int[][]>(Occupation.class);
    int placed = 0;
    for (Map.Entry<Occupation, Integer> j : jobs.entrySet())
    {
      int share = (int)Math.round((double)n * j.getValue() / Math.max(1, adults));
      int[][] cells = new int[2][Demographics.ADULT_AGE];
      for (int i = 0; i < share && placed < n; i++, placed++)
      {
        cells[placed % 2][(placed / 2) % Demographics.ADULT_AGE]++;
      }
      kids.put(j.getKey(), cells);
    }
    pop.getDemographics().addChildren(kids);
  }

  // ---------------------------------------------------------------------
  // Settlements, events, and expeditions
  // ---------------------------------------------------------------------

  // Every settled tile on the map: the starting ones plus any founded or
  //  grown into since. Tiles that touch are grouped into Settlements (see
  //  regroup).
  private ArrayList<Coordinate> settlements = new ArrayList<Coordinate>();
  // The settlements: groups of settled tiles that touch on a side
  private ArrayList<Settlement> settlement_groups = new ArrayList<Settlement>();
  // Id for the next new Settlement (also picks its name)
  private int next_settlement_id = 1;
  // Grouping a loaded world: nothing new is happening, so nothing to log
  private transient boolean quiet_regroup = false;
  // The states: political entities that rule settlements (see assignStates)
  private ArrayList<State> realms = new ArrayList<State>();
  // Id for the next new State
  private long next_state_id = 1;

  public List<State> getRealms()
  {
    if (realms == null) realms = new ArrayList<State>();
    return realms;
  }
  // Everything sent out exploring, including finished ones
  private ArrayList<Expedition> expeditions = new ArrayList<Expedition>();
  // Every project ordered, including finished ones
  private ArrayList<Project> projects = new ArrayList<Project>();
  // Trade between settlements (buy orders, shipments)
  private final Trade trade = new Trade();

  public Trade getTrade()
  {
    return trade;
  }
  // Notable things that happened, oldest first, for the GUI's event log
  private ArrayList<String> event_log = new ArrayList<String>();

  public ArrayList<Coordinate> getSettlements()
  {
    return settlements;
  }

  public List<Settlement> getSettlementGroups()
  {
    return settlement_groups;
  }

  // The settlement tile 'c' is part of, or null
  public Settlement settlementOf(Coordinate c)
  {
    if (c == null) return null;
    Tile t = getTile(c);
    return t == null ? null : t.getSettlement();
  }

  // Where trade for the settlement at 'c' is addressed: its seat ('c'
  //  itself if it isn't in one)
  public Coordinate seatOf(Coordinate c)
  {
    Settlement g = settlementOf(c);
    return g == null ? c : g.getSeat();
  }

  // The Policy a tile goes by: its State's, or its own
  private Policy policyFor(Coordinate c)
  {
    State st = states.get(c);
    return st != null ? st.getPolicy() : map.get(c).getPolicy();
  }

  // Sides of a tile: N, E, S, W
  private static final int[][] SIDES = { { 0, -1 }, { 1, 0 }, { 0, 1 }, { -1, 0 } };

  // Group settled tiles that touch on a side into Settlements. Run at the
  //  start and end of every week (tiles get settled and die out) and when a
  //  world is loaded.
  //  - Tiles settled next to a settlement join it, bringing their goods
  //  - Settlements that grow into each other merge: the one with more
  //    people keeps its name, seat and prices
  //  - A settlement cut in two splits: the part with its seat keeps it, the
  //    other gets a new name and its people's share of the stores
  //  - A tile that's no longer settled leaves with nothing
  public void regroup()
  {
    if (settlement_groups == null) settlement_groups = new ArrayList<Settlement>();
    // Touching settled tiles, in the order they were settled
    LinkedHashSet<Coordinate> todo = new LinkedHashSet<Coordinate>(settlements);
    List<List<Coordinate>> parts = new ArrayList<List<Coordinate>>();
    while (!todo.isEmpty())
    {
      Coordinate start = todo.iterator().next();
      todo.remove(start);
      List<Coordinate> part = new ArrayList<Coordinate>();
      ArrayDeque<Coordinate> queue = new ArrayDeque<Coordinate>();
      queue.add(start);
      while (!queue.isEmpty())
      {
        Coordinate c = queue.poll();
        part.add(c);
        for (int[] d : SIDES)
        {
          Coordinate n = getCoordinate(c.x + d[0], c.y + d[1]);
          if (n != null && todo.remove(n)) queue.add(n);
        }
      }
      parts.add(part);
    }

    // The part each existing settlement continues in: the one with its
    //  seat, else the one with most of its tiles
    Map<Settlement, Integer> home = new LinkedHashMap<Settlement, Integer>();
    Map<Settlement, Integer> people = new LinkedHashMap<Settlement, Integer>();
    Map<Settlement, List<Tile>> old_tiles = new LinkedHashMap<Settlement, List<Tile>>();
    for (Settlement g : settlement_groups)
    {
      people.put(g, g.getPopulation());
      old_tiles.put(g, new ArrayList<Tile>(g.getTiles()));
      int best = -1, best_count = 0;
      for (int i = 0; i < parts.size(); i++)
      {
        int count = 0;
        for (Coordinate c : parts.get(i)) if (getTile(c).getSettlement() == g) count++;
        if (count == 0) continue;
        if (parts.get(i).contains(g.getSeat())) { best = i; break; }
        if (count > best_count) { best = i; best_count = count; }
      }
      if (best >= 0) home.put(g, best);
    }

    ArrayList<Settlement> next = new ArrayList<Settlement>();
    Map<Settlement, Integer> people_left = new LinkedHashMap<Settlement, Integer>(people);
    for (int i = 0; i < parts.size(); i++)
    {
      List<Coordinate> part = parts.get(i);
      // Settlements that continue here; the one with most people goes on
      List<Settlement> here = new ArrayList<Settlement>();
      for (Map.Entry<Settlement, Integer> h : home.entrySet()) if (h.getValue() == i) here.add(h.getKey());
      Settlement keep = null;
      for (Settlement g : here) if (keep == null || people.get(g) > people.get(keep)) keep = g;
      if (keep == null)
      {
        keep = new Settlement(next_settlement_id++, part.get(0), new EnumMap<Resource, Integer>(Resource.class));
        if (!quiet_regroup) logEvent(String.format("A new settlement, %s, at %s", keep.getName(), part.get(0)));
      }
      for (Settlement g : here)
      {
        if (g == keep) continue;
        for (Map.Entry<Resource, Integer> e : g.getStore().entrySet()) keep.addResource(e.getKey(), e.getValue());
        g.getStore().clear();
        keep.getMarket().absorb(g.getMarket());
        if (!quiet_regroup) logEvent(String.format("%s and %s have grown together into one settlement, %s", keep.getName(), g.getName(), keep.getName()));
        if (keep.getState() == null) keep.setState(g.getState());
        if (!quiet_regroup && g.getState() != keep.getState() && keep.getState() != null)
        {
          logEvent(String.format("%s is now part of %s", g.getName(), keep.getState().getName()));
        }
      }
      // Tiles new to it: newly settled ones bring their goods; ones split
      //  off another settlement bring their people's share of its stores
      Map<Settlement, Integer> split_people = new LinkedHashMap<Settlement, Integer>();
      for (Coordinate c : part)
      {
        Tile t = getTile(c);
        Settlement was = t.getSettlement();
        if (was == keep || here.contains(was)) continue;
        if (was == null)
        {
          if (t.getResources() != keep.getStore())
          {
            for (Map.Entry<Resource, Integer> e : t.getResources().entrySet()) keep.addResource(e.getKey(), e.getValue());
          }
          keep.getMarket().absorb(t.getOwnMarket());
          t.setOwnMarket(null);
        }
        else
        {
          split_people.merge(was, t.getPopulation().getPopulation(), Integer::sum);
        }
      }
      for (Map.Entry<Settlement, Integer> sp : split_people.entrySet())
      {
        Settlement was = sp.getKey();
        int left = people_left.getOrDefault(was, 0);
        double share = left > 0 ? Math.min(1.0, (double)sp.getValue() / left) : 0.0;
        people_left.put(was, left - sp.getValue());
        for (Map.Entry<Resource, Integer> e : new ArrayList<Map.Entry<Resource, Integer>>(was.getStore().entrySet()))
        {
          int q = (int)Math.round(e.getValue() * share);
          if (q > 0) keep.addResource(e.getKey(), was.extractResource(e.getKey(), q));
        }
        Market part_market = new Market();
        was.getMarket().splitInto(part_market, share);
        keep.getMarket().absorb(part_market);
        if (keep.getState() == null) keep.setState(was.getState());
        if (!quiet_regroup) logEvent(String.format("%s has split off from %s", keep.getName(), was.getName()));
      }
      // Its tiles now
      keep.getTiles().clear();
      for (Coordinate c : part)
      {
        Tile t = getTile(c);
        t.setSettlement(keep, keep.getStore());
        keep.getTiles().add(t);
      }
      if (!part.contains(keep.getSeat()))
      {
        Coordinate seat = part.get(0);
        for (Coordinate c : part)
        {
          Tile t = getTile(c), best = getTile(seat);
          if (t.getInfrastructureLevel() > best.getInfrastructureLevel()
              || (t.getInfrastructureLevel() == best.getInfrastructureLevel()
                  && t.getPopulation().getPopulation() > best.getPopulation().getPopulation()))
          {
            seat = c;
          }
        }
        keep.setSeat(seat);
      }
      next.add(keep);
    }

    // Tiles no longer settled leave; a settlement that's gone altogether
    //  leaves its stores on the last of its tiles
    for (Settlement g : settlement_groups)
    {
      boolean gone = !next.contains(g);
      boolean stores_given = false;
      for (Tile t : old_tiles.get(g))
      {
        if (t.getSettlement() != g) continue;
        if (next.contains(g) && g.getTiles().contains(t)) continue;
        if (gone && !stores_given)
        {
          t.setSettlement(null, g.getStore());
          t.setOwnMarket(g.getMarket());
          stores_given = true;
        }
        else
        {
          t.setSettlement(null, new EnumMap<Resource, Integer>(Resource.class));
        }
      }
    }
    settlement_groups = next;
    assignStates();
  }

  // ---------------------------------------------------------------------
  // States
  // ---------------------------------------------------------------------

  // Which State each settlement is part of:
  //  - each starting settlement founds a State (a kingdom ruled from it)
  //  - a settlement founded by an expedition joins the State of the
  //    settlement the expedition set out from
  //  - settlements that grow into each other: the one that goes on keeps
  //    its State (see regroup)
  //  Also works out the states of a world saved before there were any.
  //  Settlements that fit none of these stay independent.
  private void assignStates()
  {
    if (realms == null) realms = new ArrayList<State>();
    for (Settlement g : settlement_groups)
    {
      if (g.getState() != null) continue;
      for (Coordinate c : starting_settlements)
      {
        if (g.contains(c))
        {
          foundState(g);
          break;
        }
      }
    }
    boolean changed = true;
    while (changed)
    {
      changed = false;
      for (Settlement g : settlement_groups)
      {
        if (g.getState() != null) continue;
        for (Expedition e : expeditions)
        {
          if (e.getFounded() == null || !g.contains(e.getFounded())) continue;
          Settlement from = settlementOf(e.getHome());
          if (from == null || from == g || from.getState() == null) continue;
          g.setState(from.getState());
          changed = true;
          if (!quiet_regroup)
          {
            logEvent(String.format("%s, founded by an expedition from %s, is part of %s", g.getName(), from.getName(),
              from.getState().getName()));
          }
          break;
        }
      }
    }
    // Who rules what now; a State with nothing left falls, one that lost
    //  its capital rules from its biggest settlement
    for (State st : realms) st.getMembers().clear();
    for (Settlement g : settlement_groups)
    {
      if (g.getState() != null && realms.contains(g.getState())) g.getState().getMembers().add(g);
    }
    for (State st : new ArrayList<State>(realms))
    {
      if (st.getMembers().isEmpty())
      {
        realms.remove(st);
        if (!quiet_regroup) logEvent(st.getName() + " has fallen: none of its settlements are left");
        continue;
      }
      if (!st.getMembers().contains(st.getCapital()))
      {
        Settlement biggest = null;
        for (Settlement g : st.getMembers()) if (biggest == null || g.getPopulation() > biggest.getPopulation()) biggest = g;
        st.setCapital(biggest);
        if (!quiet_regroup) logEvent(st.getName() + " is now ruled from " + biggest.getName());
      }
    }
    computeTerritory();
  }

  // How far a State's land reaches from each of its settled tiles: the
  //  5x5 square around it
  public static final int TERRITORY_RADIUS = 2;
  // The land each State rules (see computeTerritory); worked out again
  //  whenever settlements change, so not saved
  private transient Map<Coordinate, State> territory = new HashMap<Coordinate, State>();

  // A State rules the land within TERRITORY_RADIUS of every tile of its
  //  settlements (not the sea). Where two States reach the same tile, the
  //  one whose nearest settled tile is closer has it (square steps first,
  //  then straight-line distance); a tile exactly halfway belongs to
  //  neither, which is where the border runs. Settled tiles always belong
  //  to their own settlement's State.
  private void computeTerritory()
  {
    territory = new HashMap<Coordinate, State>();
    Map<Coordinate, int[]> best = new HashMap<Coordinate, int[]>();
    Set<Coordinate> contested = new HashSet<Coordinate>();
    for (Settlement g : settlement_groups)
    {
      State st = g.getState();
      if (st == null) continue;
      for (Tile t : g.getTiles())
      {
        Coordinate c = t.getCoordinate();
        for (int dx = -TERRITORY_RADIUS; dx <= TERRITORY_RADIUS; dx++)
        {
          for (int dy = -TERRITORY_RADIUS; dy <= TERRITORY_RADIUS; dy++)
          {
            Coordinate n = getCoordinate(c.x + dx, c.y + dy);
            if (n == null || getTile(n).getTileType() == Tile.TileType.SEA) continue;
            if (settlementOf(n) != null) continue;
            int[] d = { Math.max(Math.abs(dx), Math.abs(dy)), dx * dx + dy * dy };
            int[] was = best.get(n);
            State holder = territory.get(n);
            if (was == null || d[0] < was[0] || (d[0] == was[0] && d[1] < was[1]))
            {
              best.put(n, d);
              territory.put(n, st);
              contested.remove(n);
            }
            else if (d[0] == was[0] && d[1] == was[1] && holder != st)
            {
              contested.add(n);
            }
          }
        }
      }
    }
    for (Coordinate c : contested) territory.remove(c);
  }

  // Tiles State 'st' rules: its settled tiles and the land around them
  public int territorySize(State st)
  {
    int n = st.getTileCount();
    if (territory != null) for (State s : territory.values()) if (s == st) n++;
    return n;
  }

  // A new State, ruled from settlement 'g' (which leaves any State it was
  //  part of)
  public State foundState(Settlement g)
  {
    State st = new State(next_state_id++, this, StateType.KINGDOM, "Kingdom of " + g.getName());
    st.setCapital(g);
    st.setFounded(Sim.getTick());
    if (g.getState() != null) g.getState().getMembers().remove(g);
    g.setState(st);
    st.getMembers().add(g);
    if (realms == null) realms = new ArrayList<State>();
    realms.add(st);
    if (!quiet_regroup) logEvent(String.format("%s is founded, ruled from %s %s", st.getName(), g.getName(), g.getSeat()));
    return st;
  }

  public boolean isSettlement(Coordinate c)
  {
    return settlements.contains(getCoordinate(c.x, c.y));
  }

  public void addSettlement(Coordinate c)
  {
    Coordinate canonical = getCoordinate(c.x, c.y);
    if (canonical != null && !settlements.contains(canonical))
    {
      settlements.add(canonical);
      // It joins (or starts) a settlement straight away
      regroup();
    }
  }

  public ArrayList<Expedition> getExpeditions()
  {
    return expeditions;
  }

  public ArrayList<Project> getProjects()
  {
    return projects;
  }

  // Projects at 'c' that haven't finished
  public ArrayList<Project> getActiveProjects(Coordinate c)
  {
    ArrayList<Project> out = new ArrayList<Project>();
    for (Project p : projects)
    {
      if (p.isActive() && p.getHome().x == c.x && p.getHome().y == c.y) out.add(p);
    }
    return out;
  }

  // Adults at 't' who could go on an expedition: everyone not already in
  //  training for something else
  public static int expeditionAdults(Tile t)
  {
    int n = 0;
    for (Occupation o : Occupation.values())
    {
      n += t.getAvailable(o) + t.getReserved(o);
    }
    return n;
  }

  // Event: the settlement at 'home' starts preparing an expedition of
  //  'scouts', 'guards' and 'settlers' with 'supply_weeks' of food. The
  //  planner gathers, makes and trains what it needs (see Project). If
  //  'auto_launch' it leaves as soon as it's ready; otherwise it waits for
  //  Project.launch().
  public Project orderExpedition(Coordinate home, int scouts, int guards, int settlers, int supply_weeks,
                                 boolean auto_launch)
  {
    return orderExpedition(home, scouts, guards, settlers, supply_weeks, auto_launch, null);
  }

  // As above, for an expedition that founds a settlement producing 'goal'
  //  (e.g. STONE) within trading range of home (null: an ordinary village)
  public Project orderExpedition(Coordinate home, int scouts, int guards, int settlers, int supply_weeks,
                                 boolean auto_launch, Resource goal)
  {
    Tile tile = getTile(home);
    if (tile == null || tile.getPopulation().getPopulation() == 0)
    {
      logEvent("Can't order an expedition from " + home + ": nobody lives there");
      return null;
    }
    if (scouts < 1)
    {
      logEvent("Can't order an expedition from " + home + ": it needs at least one scout to lead it");
      return null;
    }
    home = getCoordinate(home.x, home.y);
    // The village has to be able to supply everyone: scouts and guards are
    //  trained from its adults, and settlers are its farmers, laborers and
    //  peasants. An order it can never fill would wait forever.
    int adults = expeditionAdults(tile);
    int eligible = 0;
    for (Occupation o : new Occupation[] { Occupation.FARMER, Occupation.LABORER, Occupation.PEASANT })
    {
      eligible += tile.getAvailable(o) + tile.getReserved(o);
    }
    if (scouts + guards + settlers > adults)
    {
      logEvent(String.format("Can't order an expedition of %d people from %s: only %d adults there can go",
        scouts + guards + settlers, home, adults));
      return null;
    }
    if (settlers > eligible)
    {
      logEvent(String.format("Can't order %d settlers from %s: only %d farmers, laborers and peasants there",
        settlers, home, eligible));
      return null;
    }
    // Settlers bring their families: the village's share of children per adult
    Population pop = tile.getPopulation();
    int children = (int)Math.round((double)settlers * pop.getChildCount() / Math.max(1, pop.getAdultCount()));
    Project p = new Project(projects.size() + 1, home, scouts, guards, settlers, children, supply_weeks, auto_launch,
      goal);
    projects.add(p);
    logEvent(String.format("%s ordered at %s: an expedition of %d scouts, %d guards and %d settlers (with %d "
      + "children) with %d weeks of food%s. Needs %s. %s", p.getName(), home, scouts, guards, settlers, children,
      supply_weeks, goal != null ? ", to find land that produces " + goal : "",
      p.getKit(), auto_launch ? "It will leave as soon as it's ready." : "It will wait for the order to launch."));
    return p;
  }

  // Send the expedition 'p' has prepared: its scouts, guards and settlers
  //  leave with the kit it gathered. Called by Project.launch().
  public Expedition launchOutfittedExpedition(Project p)
  {
    Coordinate home = p.getHome();
    Tile tile = getTile(home);
    Population pop = tile.getPopulation();
    Population members = new Population();
    pullOccupation(pop, members, Occupation.SCOUT, p.scouts);
    pullOccupation(pop, members, Occupation.GUARD, p.guards);
    int left = p.settlers;
    for (Occupation o : new Occupation[] { Occupation.FARMER, Occupation.LABORER, Occupation.PEASANT })
    {
      left -= pullOccupation(pop, members, o, left);
    }
    // Their families come too
    int children = pop.transferChildren(members, p.children);
    int bread = p.takeFromStore(Resource.BREAD, p.getKit().getOrDefault(Resource.BREAD, 0));
    Map<Resource, Integer> cargo = new EnumMap<Resource, Integer>(Resource.class);
    for (Resource r : new Resource[] { Resource.TOOLS, Resource.WEAPONS })
    {
      int n = p.takeFromStore(r, p.getKit().getOrDefault(r, 0));
      if (n > 0) cargo.put(r, n);
    }
    Expedition e = new Expedition(expeditions.size() + 1, home, members, bread, cargo);
    e.setGoal(p.getGoal());
    expeditions.add(e);
    logEvent(String.format("Expedition #%d left %s (%s): %d scouts, %d guards, %d settlers, %d children, %d bread, %s",
      e.getId(), home, p.getName(), members.queryNumOfOccupation(Occupation.SCOUT),
      members.queryNumOfOccupation(Occupation.GUARD),
      members.getAdultCount() - members.queryNumOfOccupation(Occupation.SCOUT)
        - members.queryNumOfOccupation(Occupation.GUARD), children, bread, cargo));
    return e;
  }

  public ArrayList<String> getEventLog()
  {
    return event_log;
  }

  // ---------------------------------------------------------------------
  // Infrastructure: building, upkeep, and population caps (Infrastructure)
  // ---------------------------------------------------------------------

  // Smallest number of adults who'll take on building a level
  public static final int MIN_BUILDERS = 5;
  // Fewest people who move out together when a Tile is over its cap
  public static final int MIN_EMIGRANTS = 8;
  // Over its cap, a Tile is brought down to this share of it
  public static final double OVERFLOW_TARGET = 0.9;
  // Weeks between moves out of the same Tile
  public static final int OVERFLOW_COOLDOWN_WEEKS = 13;
  // Raw materials one upkeep worker can gather from the land in a week
  public static final int UPKEEP_GATHER_PER_WORKER = 2;
  // What emigrants take along: their share of these
  private static final Resource[] EMIGRANT_GOODS = {
    Resource.BREAD, Resource.MEAT, Resource.WHEAT, Resource.TOOLS, Resource.WEAPONS,
    Resource.LOGS, Resource.STONE, Resource.LUMBER, Resource.CP };
  private final Map<Coordinate, Long> last_overflow = new HashMap<Coordinate, Long>();

  // Weeks of food a settlement tile tries to keep; below SHARE_WANT_WEEKS
  //  it gets bread from side neighbours holding more than SHARE_KEEP_WEEKS
  public static final int SHARE_WANT_WEEKS = 4;
  public static final int SHARE_KEEP_WEEKS = 3;
  // Pairs of tiles already announced as sharing food
  private final Set<String> sharing_announced = new HashSet<String>();

  // Settlement tiles side by side act as one settlement for food (the
  //  central planner): a tile short of food gets BREAD from its side
  //  neighbours' spare stock. Lets a hamlet that has just split off live
  //  while it clears its fields.
  public void shareFood()
  {
    for (Coordinate c : settlements)
    {
      Tile t = getTile(c);
      int need = t.getPopulation().getBreadNeededPerWeek();
      int want = need * SHARE_WANT_WEEKS - Food.total(t);
      if (need == 0 || want <= 0) continue;
      for (Coordinate n : Infrastructure.ringNeighbours(this, c))
      {
        if (want <= 0) break;
        if (!isSettlement(n)) continue;
        Tile nt = getTile(n);
        int spare = nt.getResourceQuantity(Resource.BREAD) - nt.getPopulation().getBreadNeededPerWeek() * SHARE_KEEP_WEEKS;
        int send = Math.min(want, spare);
        if (send <= 0) continue;
        nt.extractResource(Resource.BREAD, send);
        t.addResource(Resource.BREAD, send);
        want -= send;
        if (sharing_announced.add(n + ">" + c))
        {
          logEvent(n + " started sending bread to its neighbour " + c + " (it's short of food)");
        }
      }
    }
  }

  // Settlements running short of food (under SHARE_WANT_WEEKS, after
  //  neighbours have shared) buy BREAD, paying with goods they can spare
  public void postFoodOrders()
  {
    trade.attach(this);
    for (Settlement g : settlement_groups)
    {
      Tile t = getTile(g.getSeat());
      int need = g.getBreadNeededPerWeek();
      int want = need * Trade.FOOD_KEEP_WEEKS - Food.total(t);
      if (need > 0 && Food.total(t) < need * SHARE_WANT_WEEKS && want > 0)
      {
        trade.post(g.getSeat(), Resource.BREAD, want);
      }
    }
  }

  // ---------------------------------------------------------------------
  // A settlement's week
  // ---------------------------------------------------------------------

  // A week for all of settlement 'g''s tiles together: each tile plans its
  //  food from the settlement's, then all harvest, the settlement's market
  //  runs once, all craft, everyone eats from the shared stores, and the
  //  stores spoil and regrow once
  private void updateSettlement(Settlement g)
  {
    List<Tile> tiles = new ArrayList<Tile>(g.getTiles());
    if (tiles.isEmpty()) return;
    planSettlementFood(g);
    for (Tile t : tiles) t.beginWeek(policyFor(t.getCoordinate()));
    for (Tile t : tiles) t.harvestPhase(t.getWeekLabor());
    Map<Occupation, Double> work = new EnumMap<Occupation, Double>(Occupation.class);
    for (Tile t : tiles)
    {
      for (Map.Entry<Occupation, Double> e : t.atWork(t.getWeekLabor()).entrySet()) work.merge(e.getKey(), e.getValue(), Double::sum);
    }
    if (g.getPopulation() > 0) g.getMarket().trade(g, work);
    for (Tile t : tiles)
    {
      t.craftPhase(t.getWeekLabor());
      t.clearFields();
    }
    // Meals from the shared stores; if there isn't enough, each tile gets
    //  its share of what there is
    int needed = g.getBreadNeededPerWeek();
    int eaten = g.getPopulation() > 0 ? g.getMarket().feed(g, needed) : 0;
    int[] share = new int[tiles.size()];
    int given = 0;
    for (int i = 0; i < tiles.size(); i++)
    {
      int need = tiles.get(i).getPopulation().getBreadNeededPerWeek();
      share[i] = needed > 0 ? (int)((long)eaten * need / needed) : 0;
      given += share[i];
    }
    for (int i = 0; given < eaten && i < tiles.size(); i++, given++) share[i]++;
    for (int i = 0; i < tiles.size(); i++)
    {
      tiles.get(i).finishWeek(policyFor(tiles.get(i).getCoordinate()), share[i]);
    }
    Tile.spoilStores(tiles.get(0), g.getMarket());
    if (g.getPopulation() > 0) g.getMarket().endWeek(g);
    // Loose logs and stone build up again towards what all its land holds
    for (Map.Entry<Resource, Double> r : Tile.REGROWTH_PER_YEAR.entrySet())
    {
      int cap = 0;
      for (Tile t : tiles) cap += t.getNatural(r.getKey());
      int have = g.getResourceQuantity(r.getKey());
      if (cap <= 0 || have >= cap) continue;
      int grow = Math.min(cap - have, Sim.roundStochastic(cap * Sim.perTick(r.getValue())));
      if (grow > 0) g.addResource(r.getKey(), grow);
    }
  }

  // Food is planned for the settlement as a whole: its farm tiles feed its
  //  town. Tiles only retrain for food when the whole settlement makes too
  //  little, and the shortfall is shared out among the tiles that make less
  //  than they eat (or by people, if none does).
  private void planSettlementFood(Settlement g)
  {
    List<Tile> tiles = g.getTiles();
    double production = 0.0, target = 0.0, needed = 0.0;
    double[] own_short = new double[tiles.size()];
    double[] need = new double[tiles.size()];
    double own_total = 0.0, need_total = 0.0;
    for (int i = 0; i < tiles.size(); i++)
    {
      double[] o = tiles.get(i).foodOutlook();
      production += o[0];
      target += o[1];
      needed += o[2];
      own_short[i] = Math.max(0.0, o[1] - o[0]);
      own_total += own_short[i];
      need[i] = o[2];
      need_total += o[2];
    }
    // This week's hunt is work too (it's in the stores already)
    double meat = g.getResourceQuantity(Resource.MEAT);
    double stores = Food.total(tiles.get(0));
    double expected = stores + production;
    production += meat;
    boolean urgent = expected < needed;
    double shortfall = (production < target || urgent) ? Math.max(target - production, needed - expected) : 0.0;
    for (int i = 0; i < tiles.size(); i++)
    {
      double weight = own_total > 0.0 ? own_short[i] / own_total : (need_total > 0.0 ? need[i] / need_total : 0.0);
      tiles.get(i).setGroupFood(shortfall * weight, urgent);
    }
  }

  // Weeks an order must go unfilled, with nobody in range producing it,
  //  before a settlement sends an expedition to find the resource
  public static final int RESOURCE_SEARCH_WEEKS = 8;
  // Adults a settlement needs to spare an expedition for it
  public static final int MIN_ADULTS_FOR_COLONY = 40;
  // A resource expedition: 1 scout, 2 guards, 8 settlers, 12 weeks of food
  public static final int[] COLONY_PARTY = { 1, 2, 8, 12 };
  // Raw materials worth sending an expedition for
  public static final Resource[] COLONY_RESOURCES = { Resource.STONE, Resource.LOGS, Resource.METAL };
  // Years to wait before trying again after a resource expedition failed
  //  (lost, or settled somewhere that doesn't produce it)
  public static final int COLONY_RETRY_YEARS = 5;
  // Settlement > resource: tick of the last resource expedition sent, and
  //  shortfalls already reported as hopeless (no such land within reach)
  private final Map<String, Long> colony_sent = new HashMap<String, Long>();
  private final Set<String> colony_hopeless = new HashSet<String>();

  // A settlement that has used up a raw material around it, can't harvest
  //  it on its own land, and can't buy it from anyone in range sends an
  //  expedition to find land that produces it (see SiteScore goal). The
  //  new settlement works that land and trades what it makes for food.
  public void resourceExpeditions()
  {
    keepTradeJobsStaffed();
    List<Coordinate> seats = new ArrayList<Coordinate>();
    for (Settlement g : settlement_groups) seats.add(g.getSeat());
    for (Coordinate c : seats)
    {
      // First choice: a trading partner whose land can produce it starts to
      //  (cheaper than founding somewhere new)
      for (Resource r : COLONY_RESOURCES)
      {
        if (trade.getUnmetWeeks(c, r) >= RESOURCE_SEARCH_WEEKS && !Trade.producedNearby(this, c, r))
        {
          commission(c, r);
        }
      }
    }
    for (Coordinate c : seats)
    {
      Tile t = getTile(c);
      if (!t.getAutoExpeditions()) continue;
      if (t.getPopulation().getAdultCount() < MIN_ADULTS_FOR_COLONY) continue;
      if (!Project.wellFed(t)) continue;
      boolean busy = false;
      for (Project p : getActiveProjects(c))
      {
        if (p.getKind() == Project.Kind.EXPEDITION) busy = true;
      }
      if (busy) continue;
      for (Resource r : COLONY_RESOURCES)
      {
        if (trade.getUnmetWeeks(c, r) < RESOURCE_SEARCH_WEEKS) continue;
        if (Trade.producedNearby(this, c, r)) continue;
        String key = c + ">" + r;
        // Sent one recently (it may still be travelling, or its quarry
        //  still be getting going)
        Long sent = colony_sent.get(key);
        if (sent != null && Sim.getTick() - sent < COLONY_RETRY_YEARS * Sim.WEEKS_PER_YEAR) continue;
        // Nowhere within trading range produces it: say so once, don't send
        if (Expedition.nearestGoalSite(this, c, c, r) == null)
        {
          if (colony_hopeless.add(key))
          {
            logEvent(String.format("%s has used up the %s around it, but no land within %.0f tiles can produce it "
              + "(it needs to be bought from further away, which trade can't do yet)", c, r, Trade.TRADE_RANGE));
          }
          continue;
        }
        colony_sent.put(key, Sim.getTick());
        logEvent(String.format("%s has used up the %s around it, can't produce it on its own land, and nobody "
          + "nearby sells any: sending an expedition to find land that does", c, r));
        orderExpedition(c, COLONY_PARTY[0], COLONY_PARTY[1], COLONY_PARTY[2], COLONY_PARTY[3], true, r);
        break;
      }
    }
  }

  // Workers a commissioned settlement puts on the job
  public static final int COMMISSIONED_WORKERS = Project.HARVESTERS_WANTED;
  // Who learns a commissioned job, in order: spare hands, then hunters and
  //  farmers (the trade brings in food), then the village's own specialty
  private static final Occupation[] COMMISSION_SOURCES = {
    Occupation.LABORER, Occupation.PEASANT, Occupation.HIRELING, Occupation.ADVENTURER,
    Occupation.HUNTER, Occupation.FARMER };

  // 'buyer' can't get 'r': find the nearest settlement in trading range on
  //  land that can produce it and have it train workers to. Returns whether
  //  one was found (or already is producing it).
  public boolean commission(Coordinate buyer, Resource r)
  {
    List<Coordinate> partners = new ArrayList<Coordinate>();
    for (Coordinate s : settlements)
    {
      if (s != buyer && s.distance(buyer) <= Trade.TRADE_RANGE && Project.harvesterFor(getTile(s), r) != null)
      {
        partners.add(s);
      }
    }
    partners.sort((a, b) -> Double.compare(a.distance(buyer), b.distance(buyer)));
    for (Coordinate s : partners)
    {
      Tile t = getTile(s);
      Occupation job = Project.harvesterFor(t, r);
      int have = t.getAvailable(job) + t.getInTraining(job, null);
      if (have > 0) return true;
      int started = trainForTrade(t, job, COMMISSIONED_WORKERS);
      if (started > 0)
      {
        t.addTradeJob(job);
        logEvent(String.format("%s can't get %s and nobody nearby produces it, so %s (on %s land) is training %d "
          + "%ss to produce it for trade", buyer, r, s, t.getTileType().name().toLowerCase(), started, job));
        return true;
      }
    }
    return false;
  }

  // Start training up to 'n' workers at 't' as 'job' for trade, from
  //  COMMISSION_SOURCES then the village's specialty (keeping at least one
  //  of those). Returns how many started.
  private int trainForTrade(Tile t, Occupation job, int n)
  {
    List<Occupation> sources = new ArrayList<Occupation>(Arrays.asList(COMMISSION_SOURCES));
    if (t.getSpecialty() != null && t.getSpecialty() != job) sources.add(t.getSpecialty());
    int started = 0;
    for (Occupation src : sources)
    {
      if (started >= n) break;
      int free = t.getAvailable(src);
      if (src == Occupation.LABORER) free -= t.getLaborersOnFood();
      if (src == t.getSpecialty()) free -= 1;
      if (free <= 0) continue;
      List<Occupation> path = Training.path(src, job);
      if (path == null || path.isEmpty()) continue;
      started += t.startTraining("Trade", src, path, Math.min(n - started, free));
    }
    return started;
  }

  // Keep trade jobs staffed: a commissioned job always has someone at it,
  //  and a village's specialty has enough workers that what they make buys
  //  the bread everyone eats (with FOOD_SURPLUS to spare). Without that, a
  //  lumber camp whose lumberjacks grew old lived off hunters on land with
  //  no game left, until it starved.
  private void keepTradeJobsStaffed()
  {
    for (Coordinate c : settlements)
    {
      Tile t = getTile(c);
      int adults = t.getPopulation().getAdultCount();
      for (Occupation job : t.getTradeJobs())
      {
        int want = 1;
        double per_worker = t.tradeValuePerWorker(job);
        if (job == t.getSpecialty() && per_worker > 0.0)
        {
          double food = t.getPopulation().getBreadNeededPerWeek() * (1.0 + Tile.FOOD_SURPLUS);
          want = Math.max(1, (int)Math.ceil(food / per_worker));
        }
        want = Math.min(want, adults - 1);
        int have = t.getAvailable(job) + t.getInTraining(job, null);
        if (have < want)
        {
          trainForTrade(t, job, want - have);
        }
      }
    }
  }

  // The active construction project at 'c', if any
  public Project getConstruction(Coordinate c)
  {
    for (Project p : getActiveProjects(c))
    {
      if (p.getKind() == Project.Kind.INFRASTRUCTURE) return p;
    }
    return null;
  }

  // Start building the Tile at 'c' up a level, if it may: it builds on its
  //  own, has enough people, isn't at the top, nothing is underway, and the
  //  ring rule allows it
  public Project startConstruction(Coordinate c)
  {
    Tile t = getTile(c);
    if (t == null || !t.getAutoUpgrade()) return null;
    int next = t.getInfrastructureLevel() + 1;
    if (next > Infrastructure.MAX_LEVEL) return null;
    if (t.getPopulation().getAdultCount() < MIN_BUILDERS) return null;
    if (getConstruction(c) != null) return null;
    if (!Infrastructure.ringAllows(this, c, next)) return null;
    c = getCoordinate(c.x, c.y);
    Project p = new Project(projects.size() + 1, c, next);
    projects.add(p);
    logEvent(String.format("%s started at %s: build up to infrastructure %d. Needs %s and %d worker-weeks.",
      p.getName(), c, next, p.getKit(), p.getLaborNeeded()));
    return p;
  }

  // Pick up raw material 'r' lying on the 5x5 area around 'home' (not other
  //  settlements), up to 'max', into the stock at 'home'
  public int gatherAround(Coordinate home, Resource r, int max)
  {
    int got = 0;
    for (int ring = 1; ring <= SiteScore.RADIUS && got < max; ring++)
    {
      for (int dx = -ring; dx <= ring && got < max; dx++)
      {
        for (int dy = -ring; dy <= ring && got < max; dy++)
        {
          if (Math.max(Math.abs(dx), Math.abs(dy)) != ring) continue;
          Coordinate c = getCoordinate(home.x + dx, home.y + dy);
          if (c == null || isSettlement(c)) continue;
          got += getTile(c).extractResource(r, max - got);
        }
      }
    }
    if (got > 0) getTile(home).addResource(r, got);
    return got;
  }

  // One week of upkeep at 'c' (Infrastructure.upkeepLaborPerWeek and
  //  upkeepPerYear). Workers are set aside for next week; when materials
  //  run short they gather raw ones from the land around. What can't be
  //  paid adds to disrepair, and DISREPAIR_WEEKS of it costs a level.
  public void payUpkeep(Coordinate c)
  {
    Tile t = getTile(c);
    int level = t.getInfrastructureLevel();
    t.releaseReserved("Upkeep");
    if (level <= 0)
    {
      t.setDisrepair(0.0);
      return;
    }
    int want = Sim.roundStochastic(Infrastructure.upkeepLaborPerWeek(level));
    // Upkeep comes first, so food workers pitch in if need be
    int workers = want > 0 ? t.reserveWorkers("Upkeep", want, true) : 0;
    double unpaid = want > 0 ? (double)(want - workers) / want : 0.0;

    Map<Resource, Double> owed = t.getUpkeepOwed();
    int gather = workers * UPKEEP_GATHER_PER_WORKER;
    boolean behind = false;
    for (Map.Entry<Resource, Integer> u : Infrastructure.upkeepPerYear(level).entrySet())
    {
      Resource r = u.getKey();
      double due = owed.getOrDefault(r, 0.0) + Sim.perTick(u.getValue());
      int whole = (int)Math.floor(due);
      if (whole > t.getResourceQuantity(r) && !Recipe.isCrafted(r) && gather > 0)
      {
        gather -= gatherAround(c, r, Math.min(gather, whole - t.getResourceQuantity(r)));
      }
      int paid = t.extractResource(r, whole);
      due -= paid;
      owed.put(r, due);
      // Running short: buy half a year's worth, and if this land can be
      //  worked for it, train someone to (e.g. a miner on hills)
      if (due >= 1.0 || t.getResourceQuantity(r) < u.getValue() / 2)
      {
        trade.post(c, r, (int)Math.ceil(due) + u.getValue() / 2 - t.getResourceQuantity(r));
        Occupation job = Project.harvesterFor(t, r);
        if (job != null && t.getAvailable(job) + t.getInTraining(job, null) == 0)
        {
          Project.trainWorkers(t, "Upkeep", job, 1);
        }
      }
      // More than half a year behind on a material
      if (due > u.getValue() * 0.5) behind = true;
    }
    if (behind) unpaid = 1.0;
    t.setDisrepair(unpaid > 0.0 ? t.getDisrepair() + unpaid : t.getDisrepair() - 0.25);
    if (t.getDisrepair() >= Infrastructure.DISREPAIR_WEEKS)
    {
      t.setInfrastructureLevel(level - 1);
      t.setDisrepair(0.0);
      owed.clear();
      logEvent(c + " fell into disrepair: infrastructure dropped to " + (level - 1)
        + (behind ? " (upkeep materials ran out)" : " (nobody to keep it up)"));
    }
  }

  // Keep a year of the crafted upkeep materials at 'c' in stock by ordering
  //  them from makers here, training a maker if there's none. Nothing else
  //  makes TOOLS (they have no default recipe), so level 4's 10 TOOLS a year
  //  went unpaid and the level fell every year or so.
  public void orderUpkeepCrafting(Coordinate c)
  {
    Tile t = getTile(c);
    int level = t.getInfrastructureLevel();
    if (level <= 0) return;
    for (Map.Entry<Resource, Integer> u : Infrastructure.upkeepPerYear(level).entrySet())
    {
      Resource r = u.getKey();
      if (!Recipe.isCrafted(r)) continue;
      int ordered = 0;
      for (Map.Entry<Recipe, Integer> o : t.getProductionOrders().entrySet())
      {
        if (o.getKey().product == r) ordered += Math.max(0, o.getValue());
      }
      int owed = (int)Math.ceil(t.getUpkeepOwed().getOrDefault(r, 0.0));
      int short_by = u.getValue() + owed - t.getResourceQuantity(r) - ordered;
      if (short_by <= 0) continue;
      // A recipe whose maker is here, else one whose inputs are here
      Recipe choice = null;
      for (Recipe recipe : Recipe.forProduct(r))
      {
        boolean maker = t.getAvailable(recipe.maker) + t.getInTraining(recipe.maker, null) > 0;
        boolean inputs = true;
        for (Map.Entry<Resource, Double> in : recipe.inputs.entrySet())
        {
          if (t.getResourceQuantity(in.getKey()) < in.getValue() * short_by) inputs = false;
        }
        int score = (maker ? 2 : 0) + (inputs ? 1 : 0);
        int best = choice == null ? -1
          : (t.getAvailable(choice.maker) + t.getInTraining(choice.maker, null) > 0 ? 2 : 0);
        if (choice == null || score > best) choice = recipe;
      }
      if (choice == null) continue;
      t.addProductionOrder(choice, short_by);
      // Inputs the village doesn't have are bought
      for (Map.Entry<Resource, Double> in : choice.inputs.entrySet())
      {
        int need = (int)Math.ceil(in.getValue() * short_by) - t.getResourceQuantity(in.getKey());
        if (need > 0 && Trade.tradable(in.getKey())) trade.post(c, in.getKey(), need);
      }
      if (t.getAvailable(choice.maker) + t.getInTraining(choice.maker, null) == 0)
      {
        Project.trainWorkers(t, "Upkeep", choice.maker, 1);
      }
    }
  }

  // People over the cap for the infrastructure level at 'c' move out to a
  //  random side neighbour (on land, with room), taking their share of the
  //  stores. An empty neighbour becomes a new settlement.
  public void overflow(Coordinate c)
  {
    Tile t = getTile(c);
    Population pop = t.getPopulation();
    int total = pop.getPopulation();
    int cap = Infrastructure.popCap(t.getInfrastructureLevel());
    if (total <= cap) return;
    Long last = last_overflow.get(c);
    if (last != null && Sim.getTick() - last < OVERFLOW_COOLDOWN_WEEKS) return;
    int moving = Math.max(MIN_EMIGRANTS, total - (int)Math.floor(cap * OVERFLOW_TARGET));
    moving = Math.min(moving, total / 2);
    if (moving <= 0) return;

    // Somewhere to go: a side neighbour with room for them. Sides holding
    //  back this Tile's next level (Infrastructure.ringBlockers) are tried
    //  first, in random order, then the rest: people settle where the
    //  village most needs to grow.
    List<Coordinate> options = Infrastructure.ringNeighbours(this, c);
    Collections.shuffle(options, Sim.rng);
    final List<Coordinate> blocking = Infrastructure.ringBlockers(this, c, t.getInfrastructureLevel() + 1);
    options.sort((a, b) -> Boolean.compare(!blocking.contains(a), !blocking.contains(b)));
    // If none has room for them all, as many go as the roomiest one takes
    //  (the rest follow once the cooldown is over)
    Coordinate dest = null;
    int most_room = 0;
    Coordinate roomiest = null;
    for (Coordinate n : options)
    {
      Tile nt = getTile(n);
      int room = Infrastructure.popCap(nt.getInfrastructureLevel()) - nt.getPopulation().getPopulation();
      if (room >= moving)
      {
        dest = n;
        break;
      }
      if (room > most_room)
      {
        most_room = room;
        roomiest = n;
      }
    }
    if (dest == null)
    {
      if (roomiest == null || most_room < MIN_EMIGRANTS) return;
      dest = roomiest;
      moving = most_room;
    }

    // Children in proportion; adults from each job in proportion, not
    //  counting anyone in training or set aside
    int kids = Math.min(pop.getChildCount(), (int)Math.round((double)moving * pop.getChildCount() / total));
    int adults = moving - kids;
    Map<Occupation, Integer> free = new EnumMap<Occupation, Integer>(Occupation.class);
    int free_adults = 0;
    for (Occupation o : Occupation.values())
    {
      int n = t.getAvailable(o);
      if (n > 0)
      {
        free.put(o, n);
        free_adults += n;
      }
    }
    if (free_adults == 0) return;
    last_overflow.put(c, Sim.getTick());
    Population movers = new Population();
    int moved_adults = 0;
    for (Map.Entry<Occupation, Integer> f : free.entrySet())
    {
      int n = (int)Math.round((double)adults * f.getValue() / free_adults);
      n = Math.min(n, adults - moved_adults);
      if (n > 0) moved_adults += pop.transferOccupation(movers, f.getKey(), n);
    }
    int moved_kids = pop.transferChildren(movers, kids);

    // Their share of the stores
    double share = (double)(moved_adults + moved_kids) / total;
    Tile dt = getTile(dest);
    Map<Resource, Integer> taken = new EnumMap<Resource, Integer>(Resource.class);
    for (Resource r : EMIGRANT_GOODS)
    {
      int n = t.extractResource(r, (int)Math.floor(t.getResourceQuantity(r) * share));
      if (n > 0)
      {
        dt.addResource(r, n);
        taken.put(r, n);
      }
    }
    dt.getPopulation().absorbPopulation(movers);
    boolean is_new = !isSettlement(dest);
    if (is_new)
    {
      addSettlement(dest);
      dt.setAutoUpgrade(true);
    }
    logEvent(String.format("%s is over its population cap of %d (infrastructure %d): %d people (%d adults, "
      + "%d children) moved to %s%s, taking %s", c, cap, t.getInfrastructureLevel(), moved_adults + moved_kids,
      moved_adults, moved_kids, dest, is_new ? " and started a new settlement" : "", taken));
  }

  // Record a notable event with the current date
  public void logEvent(String message)
  {
    String line = Sim.getDateString() + ": " + message;
    event_log.add(line);
    System.out.println("EVENT - " + line);
  }

  // Whether a traveller on foot can enter the tile
  public boolean isWalkable(int x, int y)
  {
    Tile t = getTile(x, y);
    return t != null && t.getTileType() != Tile.TileType.SEA;
  }

  // HUNTERs at 'home' catch MEAT from the wild game on the land around it
  //  (the 5x5 area, SiteScore.RADIUS). Each hunter catches
  //  Tile.HUNT_RATE_PER_WEEK times the share of the area's game that's left,
  //  so hunting thins out as the animals are taken. Game is taken from each
  //  tile in proportion to what it has. Also records how much one more hunter
  //  would catch, for deciding who to retrain (Tile.retrainForFood).
  public void hunt(Coordinate home)
  {
    Tile t = getTile(home);
    if (t == null) return;
    ArrayList<Tile> area = new ArrayList<Tile>();
    double game = 0.0;
    double capacity = 0.0;
    for (int dx = -SiteScore.RADIUS; dx <= SiteScore.RADIUS; dx++)
    {
      for (int dy = -SiteScore.RADIUS; dy <= SiteScore.RADIUS; dy++)
      {
        Tile a = getTile(home.x + dx, home.y + dy);
        if (a == null || a.getGameCapacity() == 0) continue;
        area.add(a);
        game += a.getGame();
        capacity += a.getGameCapacity();
      }
    }
    double per_hunter = capacity > 0 ? Tile.HUNT_RATE_PER_WEEK * game / capacity : 0.0;
    t.setHuntYield(per_hunter);
    int hunters = t.getAvailable(Occupation.HUNTER);
    if (hunters <= 0 || game <= 0.0) return;
    double want = Math.min(game, hunters * per_hunter);
    double caught = 0.0;
    for (Tile a : area)
    {
      caught += a.takeGame(want * a.getGame() / game);
    }
    t.addProduced(Occupation.HUNTER, Resource.MEAT, Sim.roundStochastic(caught));
  }

  // Distance (in tiles) inside which a settlement makes the land safer
  public static final double SAFE_RADIUS = 2.0;
  // Distance at which the land is fully wild
  public static final double WILD_RADIUS = 8.0;
  // Hazard near a settlement, as a fraction of the wild hazard
  public static final double SETTLED_HAZARD_FACTOR = 0.25;

  // Chance that a traveller dies entering the tile at 'c'.
  //  = terrain hazard
  //  x wildness: SETTLED_HAZARD_FACTOR within SAFE_RADIUS of a settlement,
  //    rising to 1.0 at WILD_RADIUS and beyond
  //  / (1 + log10(road use)): well-travelled routes are safer
  public double getHazard(Coordinate c)
  {
    Tile t = getTile(c);
    if (t == null || t.getTileType() == Tile.TileType.SEA)
    {
      return 0.0;
    }
    double nearest = Double.MAX_VALUE;
    for (Coordinate s : settlements)
    {
      nearest = Math.min(nearest, c.distance(s));
    }
    double ramp = (nearest - SAFE_RADIUS) / (WILD_RADIUS - SAFE_RADIUS);
    double wildness = SETTLED_HAZARD_FACTOR + (1.0 - SETTLED_HAZARD_FACTOR) * Math.max(0.0, Math.min(1.0, ramp));
    double road = 1.0 + Math.log10(Math.max(1.0, t.getRoadUse()));
    return Tile.terrain_hazard.get(t.getTileType()) * wildness / road;
  }

  // How many minutes of travel a 1% chance of death is "worth" when
  //  choosing a route. Higher values make travellers take longer, safer
  //  routes.
  public static final double RISK_MINUTES_PER_PERCENT = 120.0;

  // Find the best route on foot from 'start' to 'end', trading off travel
  //  time against danger: each step costs the tile's travel time plus
  //  RISK_MINUTES_PER_PERCENT for each 1% chance of dying there. Moves in all
  //  8 directions (diagonals cost more) and never enters the sea.
  // Returns the tiles to walk through, not including 'start', ending with
  //  'end'. Empty if already there, null if 'end' can't be reached.
  public ArrayList<Coordinate> findSafestPath(Coordinate start, Coordinate end)
  {
    if (getTile(start) == null || !isWalkable(end.x, end.y))
    {
      return null;
    }
    ArrayList<Coordinate> path = new ArrayList<Coordinate>();
    if (start.x == end.x && start.y == end.y)
    {
      return path;
    }
    double[][] cost = new double[width][height];
    int[][] prev = new int[width][height];
    for (double[] row : cost) Arrays.fill(row, Double.MAX_VALUE);
    for (int[] row : prev) Arrays.fill(row, -1);
    // Entries are { cost, x, y }
    PriorityQueue<double[]> queue = new PriorityQueue<double[]>((a, b) -> Double.compare(a[0], b[0]));
    cost[start.x][start.y] = 0.0;
    queue.add(new double[] { 0.0, start.x, start.y });
    while (!queue.isEmpty())
    {
      double[] node = queue.poll();
      int x = (int)node[1];
      int y = (int)node[2];
      if (node[0] > cost[x][y]) continue;
      if (x == end.x && y == end.y) break;
      for (int dx = -1; dx <= 1; dx++)
      {
        for (int dy = -1; dy <= 1; dy++)
        {
          if (dx == 0 && dy == 0) continue;
          int nx = x + dx;
          int ny = y + dy;
          if (!isWalkable(nx, ny)) continue;
          double step = getTile(nx, ny).getTravelTime() + 100.0 * RISK_MINUTES_PER_PERCENT * getHazard(coordinates[nx][ny]);
          if (dx != 0 && dy != 0) step *= hypotenuse;
          double next = cost[x][y] + step;
          if (next < cost[nx][ny])
          {
            cost[nx][ny] = next;
            prev[nx][ny] = x * height + y;
            queue.add(new double[] { next, nx, ny });
          }
        }
      }
    }
    if (cost[end.x][end.y] == Double.MAX_VALUE)
    {
      return null;
    }
    int x = end.x;
    int y = end.y;
    while (!(x == start.x && y == start.y))
    {
      path.add(0, coordinates[x][y]);
      int p = prev[x][y];
      x = p / height;
      y = p % height;
    }
    return path;
  }

  // Event: send an expedition out from the settlement at 'home' to look for
  //  a place to found a new settlement.
  // 'adventurers' lead it; 'settlers' (FARMERs, then LABORERs, then
  //  PEASANTs) go along to start the new settlement. They take enough BREAD
  //  for 'supply_weeks' weeks (7 a week each), or as much as 'home' has.
  // Returns the Expedition, or null (and logs why) if it couldn't leave.
  // NOTE - Refuses to leave with less than one week of BREAD for the group;
  //  they would starve on the road.
  public Expedition launchExpedition(Coordinate home, int adventurers, int settlers, int supply_weeks)
  {
    Tile tile = getTile(home);
    if (tile == null)
    {
      logEvent("No tile at " + home + " to send an expedition from");
      return null;
    }
    home = getCoordinate(home.x, home.y);
    Population pop = tile.getPopulation();
    if (pop.queryNumOfOccupation(Occupation.ADVENTURER) < 1 || adventurers < 1)
    {
      logEvent("No adventurers at " + home + " to lead an expedition");
      return null;
    }
    // Check there's food for the trip before anyone leaves
    int group = Math.min(adventurers, pop.queryNumOfOccupation(Occupation.ADVENTURER))
      + Math.min(Math.max(0, settlers), pop.queryNumOfOccupation(Occupation.FARMER)
        + pop.queryNumOfOccupation(Occupation.LABORER) + pop.queryNumOfOccupation(Occupation.PEASANT));
    int one_week = group * Population.BREAD_PER_WEEK;
    if (tile.getResourceQuantity(Resource.BREAD) < one_week)
    {
      logEvent(String.format("Expedition from %s can't leave: %d people need at least %d bread for a week, "
        + "only %d here", home, group, one_week, tile.getResourceQuantity(Resource.BREAD)));
      return null;
    }
    Population members = new Population();
    pullOccupation(pop, members, Occupation.ADVENTURER, adventurers);
    int left = settlers;
    for (Occupation o : new Occupation[] { Occupation.FARMER, Occupation.LABORER, Occupation.PEASANT })
    {
      left -= pullOccupation(pop, members, o, left);
    }
    int people = members.getPopulation();
    int bread = tile.extractResource(Resource.BREAD, people * Population.BREAD_PER_WEEK * Math.max(0, supply_weeks));
    Expedition e = new Expedition(expeditions.size() + 1, home, members, bread);
    expeditions.add(e);
    logEvent(String.format("Expedition #%d left %s: %d adventurers, %d settlers, %d bread (%.1f weeks)",
      e.getId(), home, members.queryNumOfOccupation(Occupation.ADVENTURER),
      people - members.queryNumOfOccupation(Occupation.ADVENTURER), bread, bread / (double)Math.max(1, people * Population.BREAD_PER_WEEK)));
    if (bread < people * Population.BREAD_PER_WEEK * supply_weeks)
    {
      logEvent("Expedition #" + e.getId() + " is short of supplies: " + home + " only had " + bread + " bread");
    }
    return e;
  }

  // Move up to 'n' creatures of Occupation 'o' from 'from' to 'to'.
  //  Returns how many moved.
  private static int pullOccupation(Population from, Population to, Occupation o, int n)
  {
    return from.transferOccupation(to, o, Math.max(0, n));
  }
  //   0  1  2  3...n
  // 0    N
  // 1 W  x  E
  // 2    S
  // 3
  // .
  // n
  // Going North -> -1 height
  // Going South -> +1 height
  // Going West  -> -1 width
  // Going East  -> +1 width
  // Loading a saved world: tiles don't save their neighbour links, so
  //  link them up again
  private void readObject(java.io.ObjectInputStream in) throws java.io.IOException, ClassNotFoundException
  {
    in.defaultReadObject();
    map_neighbors();
    // Saved before tiles were grouped into settlements
    if (settlement_groups == null)
    {
      settlement_groups = new ArrayList<Settlement>();
      next_settlement_id = 1;
    }
    // Saved before there were States
    if (realms == null)
    {
      realms = new ArrayList<State>();
      next_state_id = 1;
    }
    quiet_regroup = true;
    regroup();
    quiet_regroup = false;
  }

  private void map_neighbors()
  {
    for (int i = 0; i < width; i++)
    {
      for (int j = 0; j < height; j++)
      {
        Tile tile = map.get(coordinates[i][j]);
        // North
        if (j - 1 >= 0)
        {
          tile.setNeighbor(Direction.N, map.get(coordinates[i][j - 1]));
        }
        // South
        if (j + 1 < height)
        {
          tile.setNeighbor(Direction.S, map.get(coordinates[i][j + 1]));
        }
        // East
        if (i + 1 < width)
        {
          tile.setNeighbor(Direction.E, map.get(coordinates[i + 1][j]));
        }
        // West
        if (i - 1 >= 0)
        {
          tile.setNeighbor(Direction.W, map.get(coordinates[i - 1][j]));
        }
      }
    }
  }

  public Coordinate[][] getMap()
  {
    return coordinates;
  }

  public Coordinate getCoordinate(int x, int y)
  {
    if ((x > -1) && (x < width) &&
        (y > -1) && (y < height))
    {
      return coordinates[x][y];
    }
    return null;
  }

  private Boolean verifyCoordRange(int x, int y)
  {
    if ((x > -1) && (x < width) &&
        (y > -1) && (y < height))
    {
      return true;
    }
    return false;
  }

  private Boolean verifyCoordRange(Coordinate coordinate)
  {
    if (coordinate == null)
    {
      return false;
    }
    if ((coordinate.x > -1) && (coordinate.x < width) &&
        (coordinate.y > -1) && (coordinate.y < height))
    {
      return true;
    }
    return false;
  }

  public Tile getTile(Coordinate coord)
  {
    if (verifyCoordRange(coord))
    {
      return map.get(coordinates[coord.x][coord.y]);
    }
    return null;
  }

  public Tile getTile(int x, int y)
  {
    if (verifyCoordRange(x, y))
    {
      return map.get(coordinates[x][y]);
    }
    return null;
  }

  // Verify whether the given tile exists or not
  public Boolean verifyTile(Tile t)
  {
    if (getTile(t.getCoordinate()) == null)
    {
      return false;
    }
    return true;
  }

  public void printTiles()
  {
    for (Map.Entry<Coordinate, Tile> entry : map.entrySet())
    {
      entry.getValue().printTile();
    }
  }

  public void printStateCoordinates(State s)
  {
    for (Map.Entry<Coordinate, State> entry : states.entrySet())
    {
      if (entry.getValue() == s)
      {
        System.out.println(entry.getKey());
      }
    }
  }
  public void addState(State s, Coordinate c)
  {
    Random rand = Sim.rng;
    // Assume 'c' is null here as well
    if (s == null)
    {
      s = new State((long)rand.nextInt() << 32 | rand.nextInt(), this, StateType.KINGDOM);
      c = new Coordinate(rand.nextInt(width), rand.nextInt(height));
      int max_attempts = 10;
      while (getState(c) != null)
      {
        if (max_attempts == 0) return;
        c.x = rand.nextInt(width);
        c.y = rand.nextInt(height);
        max_attempts -= 1;
      }
      states.put(coordinates[c.x][c.y], s);
    }
    else if (c != null)
    {
      if (getState(c) == null)
      {
        states.put(coordinates[c.x][c.y], s);
      }
      else
      {
        System.out.println("WARNING : Cannot add state. Invalid coordinate provided");
      }
    }
    else
    {
      System.out.println("ERROR : Cannot add state. Invalid arguments provided");
    }
  }
  // Return the state who owns the given coordinate
  public State getState(Coordinate coord)
  {
    if (verifyCoordRange(coord))
    {
      Coordinate c = coordinates[coord.x][coord.y];
      State claimed = states.get(c);
      if (claimed != null) return claimed;
      Settlement g = settlementOf(c);
      if (g != null) return g.getState();
      return territory == null ? null : territory.get(c);
    }
    return null;
  }

  // Add a given tile to State 's' by grabbing the coordinate
  public Boolean consumeTile(State s, Coordinate c)
  {
    // Make sure the coordinate is valid
    if (verifyCoordRange(c))
    {
      Coordinate coord = coordinates[c.x][c.y];
      if (!states.containsKey(coord))
      {
        System.out.println("INFO : Coordinate " + coord.toString() + " is being consumed by " + s.toString());
      }
      states.put(coord, s);
      return true;
    }
    return false;
  }

  private Boolean processMoveOrder(Order o)
  {
    Order.Item item = o.getItem();
    // Source and destination tiles of importance
    Tile origin_t = getTile(o.getOrderOrigin());
    Tile dest_t = getTile(o.getOrderTarget());
    switch (item)
    {
      case RESOURCE:
        Resource moved_r = o.getResource();
        int quantity = o.getQuantity();
        int extracted_resources = origin_t.extractResource(moved_r, quantity);
        dest_t.addResource(moved_r, extracted_resources);
        return true;
      case POPULATION:
        // Population profile of what we want to extract
        Population moved_p = o.getPopulation();
        if (moved_p != null)
        {
          // Extract population from origin tile
          Population extracted_population = origin_t.getPopulation().splitPopulation(moved_p.getCreatureList());
          if (extracted_population != null)
          {
            int emigrated = extracted_population.getPopulation();
            origin_t.migrate(emigrated);
            // Absorb the extracted population into the destination tile
            dest_t.getPopulation().absorbPopulation(extracted_population);
            dest_t.migrate(emigrated);
            return true;
          }
          else
          {
            System.out.println("ERROR : Failed to extract population! Cannot move...");
          }
        }
        else
        {
          System.out.println("ERROR : Invalid population order! Cannot move...");
        }
        break;
      // Moving GP is the equivalent of investing in a particular Tile
      case GP:
        break;
      default:
        break;
    }
    return false;
  }

  private Boolean processModOrder(Order o)
  {
    Order.Item item = o.getItem();
    // Get tile we're modifying
    Tile origin_t = getTile(o.getOrderOrigin());
    switch (item)
    {
      case POPULATION:
        // Get Occupation we're trying to generate
        Occupation new_o = o.getOccupation();
        int quant = o.getQuantity();
        if (!(new_o == null || quant < 1))
        {
          int status;
          // Farm off handling to the Tile itself then examine the status returned
          if (o.getOldOcc() == null)
          {
            status = origin_t.processOccupationOrder(new_o, quant);
          }
          else
          {
            status = origin_t.processOccupationOrder(o.getOldOcc(), new_o, quant);
          }
          if (status > 0)
          {
            System.out.println("WARNING : Failed to generate " + status + " / " + quant + " " + new_o.name());
          }
        }
        else
        {
          System.out.println("ERROR : Invalid mod occupation order! Cannot process...");
        }
        break;
      default:
        break;
    }
    return false;
  }
  // Process a given Order starting with its action
  private Boolean processOrderByAction(Order o)
  {
    Order.Actions action = o.getAction();
    Order.Item item = o.getItem();
    switch (action)
    {
      case MOVE:
        // Verify the origin & target tiles are owned by the commander of the order
        if ( (getState(o.getOrderOrigin()) == o.getOwner()) &&
             (getState(o.getOrderTarget()) == o.getOwner()) )
        {
          if (o.getTarget() != Order.Target.STATE)
          {
            return processMoveOrder(o);
          }
          else if (o.getItem() == Order.Item.GP)
          {
            // processGPAssistance(o);
          }
        }
        else
        {
          System.out.println("WARNING : Cannot move to " + o.getOrderTarget().toString() + ". Not owned");
        }
        break;
      case ATTACK:
        // if (item == Order.Item.POPULATION)
        // {
        //   processAttackOrder(o);
        // }
        break;
      case MOD:
        break;
      default:
        break;
    }
    return false;
  }
  // Process orders filtered by priority
  private LinkedList<Order> processOrderByPriority(int priority, LinkedList<Order> input_cmds)
  {
    LinkedList<Order> output_cmds = new LinkedList<Order>();
    Boolean process_order_status = false;
    Order order;
    while (input_cmds.peekFirst() != null)
    {
      order = input_cmds.poll();
      // If the current order is not the correct priority, add to output and continue
      if (order.getPriority() != priority)
      {
        output_cmds.addLast(order);
        continue;
      }
      process_order_status = processOrderByAction(order);
    }
    return output_cmds;
  }

  private class CoordNode implements java.io.Serializable
  {
    private static final long serialVersionUID = 1L;

    public int x;
    public int y;
    public Double value;
    public Direction direction;

    public CoordNode(Coordinate c)
    {
      this.x = c.x;
      this.y = c.y;
      this.value = 0.0;
      this.direction = Direction.N;
    }

    public CoordNode(int x, int y, Double v, Direction d)
    {
      this.x = x;
      this.y = y;
      this.value = v;
      this.direction = d;
    }

    public String toString()
    {
      return "("+ x + "," + y + ") " + value + " [" + direction.name() + "]";
    }
  }

  public class Path implements java.io.Serializable
  {
    private static final long serialVersionUID = 1L;

    private Coordinate start;
    private ArrayList<Direction> path;

    public Path(Coordinate start)
    {
      this.start = start;
      this.path = new ArrayList<Direction>();
    }

    public Coordinate getStart()
    {
      return start;
    }

    public Boolean addStep(Direction d)
    {
      return path.add(d);
    }
    public void addStep(int index, Direction d)
    {
      path.add(index, d);
    }

    public ArrayList<Direction> getPath()
    {
      return path;
    }

    public Boolean verifyPath()
    {
      Coordinate c = new Coordinate(start.x, start.y);
      Iterator<Direction> iter = path.iterator();
      while (iter.hasNext())
      {
        if (!verifyCoordRange(c))
        {
          System.out.println("ERROR - Invalid path with coord : " + c.toString());
          return false;
        }
        takeStep(iter.next(), c, false);
      }
      return true;
    }
  }

  // Add a path to the coordinate map. Essentially update all of the
  //  coordinates that this new path touches. Currently used to print
  //  a path map. 
  public Boolean addPath(Path p)
  {
    if (p == null)
    {
      System.out.println("ERROR - Cannot add null path in addPath()");
      return false;
    }
    if (!p.verifyPath())
    {
      System.out.println("ERROR - Cannot add invalid path in addPath()");
      return false;
    }
    Coordinate c = new Coordinate (p.getStart().x, p.getStart().y);
    Iterator<Direction> iter = p.getPath().iterator();

    while (iter.hasNext())
    {
      // Get ArrayList handle of existing paths on this coordinate
      if (paths.get(coordinates[c.x][c.y]) == null)
      {
        System.out.println("ERROR - Corrupted path map or invalid coordinate : " + c.toString());
        return false;
      }
      ArrayList<Path> list = paths.get(coordinates[c.x][c.y]);
      // Check if current path is already in this coordinate
      if (!list.contains(p))
      {
        // If we aren't able to add this path
        if (!list.add(p))
        {
          System.out.println("ERROR - Unable to add new path on : " + c.toString());
          return false;
        }
      }
      // Update coordinate based on path
      takeStep(iter.next(), c, false);
    }
    return true;
  }

  // Helper function that updates a temp Coordinate's x and y values
  //  based on the Direction object we're given.
  private void takeStep(Direction d, Coordinate coord, Boolean reverse)
  {
    switch (d)
    {
      case E:
        coord.x += reverse ? -1 : 1;
        break;
      case W:
        coord.x += reverse ? 1 : -1;
        break;
      case S:
        coord.y += reverse ? -1 : 1;
        break;
      case N:
        coord.y += reverse ? 1 : -1;
        break;
      case SE:
        coord.x += reverse ? -1 : 1;
        coord.y += reverse ? -1 : 1;
        break;
      case SW:
        coord.x += reverse ? 1 : -1;
        coord.y += reverse ? -1 : 1;
        break;
      case NE:
        coord.x += reverse ? -1 : 1;
        coord.y += reverse ? 1 : -1;
        break;
      case NW:
        coord.x += reverse ? 1 : -1;
        coord.y += reverse ? 1 : -1;
        break;
      default:
        break;
    }
    return;
  }

  // Find the shortest path between 'start' and 'end', and return
  //  the Path instance.
  private Path findShortestPath(Coordinate start, Coordinate end)
  {
    if (start == null || end == null)
    {
      return null;
    }
    if (!verifyCoordRange(start) || !verifyCoordRange(end))
    {
      return null;
    }
    System.out.println("Start : " + start.toString() + " => End : " + end.toString());
    // Initialize min_heap with override that compares CoordNodes
    PriorityQueue<CoordNode> min_heap = new PriorityQueue<CoordNode>(100, new Comparator<CoordNode>()
    {
      @Override
      public int compare(CoordNode a, CoordNode b) {
        return Double.compare(a.value, b.value);
      }
    });

    // Initialize visited grid
    CoordNode[][] v_grid = new CoordNode[width][height];
    for (int i = 0; i < width; i++)
    {
      for (int j = 0; j < height; j++)
      {
        v_grid[i][j] = new CoordNode(coordinates[i][j]);
      }
    }
    // Start min_heap with start location
    min_heap.add(v_grid[start.x][start.y]);

    int x;
    int y;

    while (min_heap.peek() != null)
    {
      CoordNode c = min_heap.poll();
      x = c.x;
      y = c.y;

      // System.out.println("c.toString() " + c.toString());
      // System.out.println("v_grid[x][y] " + v_grid[x][y]);
      // System.out.println(Arrays.toString(min_heap.toArray()));

      // Have we visited this node already? Only continue if our path
      // is the cheapest path on this node.
      if (v_grid[x][y].value > 0.0 && v_grid[x][y].value > c.value)
      {
        v_grid[x][y].value = c.value;
        v_grid[x][y].direction = c.direction;
      }
      else if (v_grid[x][y].value > 0.0)
      {
        continue;
      }

      // Update V grid with current node's value and direction
      v_grid[x][y].value = c.value;
      v_grid[x][y].direction = c.direction;

      // Got to where we needed. The shortest path is found by traversing
      // the directions to get here backwards
      if (x == end.x && y == end.y)
      {
        break;
      }

      // If we get here, we need to keep going, so attempt to go in every
      // direction
      Double new_val;
      if (verifyCoordRange(x + 1, y))
      {
        // Get travel time for the next node then update the next tile's value
        // <next tile cheapest> = <cheapest cost to get here> + <cost to get to next tile>
        new_val = v_grid[x][y].value + getTile(x + 1, y).getTravelTime();
        // Update direction taken and add to heap
        min_heap.add(new CoordNode(x + 1, y, new_val, Direction.E));
      }
      if (verifyCoordRange(x - 1, y))
      {
        new_val = v_grid[x][y].value + getTile(x - 1, y).getTravelTime();
        min_heap.add(new CoordNode(x - 1, y, new_val, Direction.W));
      }
      if (verifyCoordRange(x, y + 1))
      {
        new_val = v_grid[x][y].value + getTile(x, y + 1).getTravelTime();
        min_heap.add(new CoordNode(x, y + 1, new_val, Direction.S));
      }
      if (verifyCoordRange(x, y - 1))
      {
        new_val = v_grid[x][y].value + getTile(x, y - 1).getTravelTime();
        min_heap.add(new CoordNode(x, y - 1, new_val, Direction.N));
      }
      // DO DIAGONALS
      if (verifyCoordRange(x + 1, y + 1))
      {
        new_val = v_grid[x][y].value + getTile(x + 1, y + 1).getTravelTime() * hypotenuse;
        min_heap.add(new CoordNode(x + 1, y + 1, new_val, Direction.SE));
      }
      if (verifyCoordRange(x + 1, y - 1))
      {
        new_val = v_grid[x][y].value + getTile(x + 1, y - 1).getTravelTime() * hypotenuse;
        min_heap.add(new CoordNode(x + 1, y - 1, new_val, Direction.NE));
      }
      if (verifyCoordRange(x - 1, y + 1))
      {
        new_val = v_grid[x][y].value + getTile(x - 1, y + 1).getTravelTime() * hypotenuse;
        min_heap.add(new CoordNode(x - 1, y + 1, new_val, Direction.SW));
      }
      if (verifyCoordRange(x - 1, y - 1))
      {
        new_val = v_grid[x][y].value + getTile(x - 1, y - 1).getTravelTime() * hypotenuse;
        min_heap.add(new CoordNode(x - 1, y - 1, new_val, Direction.NW));
      }
    }

    // Start from the end tile and reverse traverse to create the path
    Path path = new Path(start);
    Coordinate coord = new Coordinate(end.x, end.y);
    // x = end.x;
    // y = end.y;
    System.out.println("Value of path found = " + v_grid[end.x][end.y].value);
    while (!(coord.x == start.x && coord.y == start.y) && verifyCoordRange(coord))
    {
      Direction step = v_grid[coord.x][coord.y].direction;
      path.addStep(0, step);
      takeStep(step, coord, true);
    }
    return path;
  }

  // Send the given population along the path, updating the Tiles
  private void travelPath(Path path, Population pop)
  {
    if (path == null)
    {
      System.out.println("ERROR - Invalid path on travelPath()");
      return;
    }
    if (pop == null)
    {
      System.out.println("ERROR - Invalid pop on travelPath()");
      return;
    }

    int pop_num = pop.getPopulation();
    Iterator<Direction> iter = path.getPath().iterator();
    Coordinate coord = path.getStart();
    Direction dir;
    Tile tile;

    // Iterate through tiles based on directions in the path
    while (iter.hasNext() && verifyCoordRange(coord))
    {
      tile = getTile(coord);
      if (tile == null)
      {
        System.out.println("ERROR - Invalid tile on travelPath() + " + coord.toString());
        break;
      }
      // Update Tile's pop traveled
      tile.migrate(pop_num);
      // Move coordinate based on direction in path
      dir = iter.next();
      takeStep(dir, coord, false);
    }
    return;
  }

  public void update()
  {
    // Printed only if something happens this week (see Sim.HeaderedStream)
    Sim.setWeekHeader("------------- " + Sim.getDateString() + " -------------");
    // Tiles settled or emptied since last week join or leave settlements
    regroup();
    trade.attach(this);
    // 0 - Hunters bring in this week's MEAT
    for (Coordinate s : settlements)
    {
      hunt(s);
    }

    // 1 - Update the Tiles: those in a Settlement together (one market,
    //  one food plan, shared meals), the rest on their own
    max_population = 0;
    for (int i = 0; i < width; i++)
    {
      for (int j = 0; j < height; j++)
      {
        Coordinate coord = coordinates[i][j];
        if (coord == null || map.get(coord).getSettlement() != null) continue;
        map.get(coord).update(policyFor(coord));
      }
    }
    for (Settlement g : new ArrayList<Settlement>(settlement_groups))
    {
      updateSettlement(g);
    }
    for (int i = 0; i < width; i++)
    {
      for (int j = 0; j < height; j++)
      {
        if (coordinates[i][j] != null)
        {
          max_population = Math.max(map.get(coordinates[i][j]).getPopulation().getPopulation(), max_population);
        }
      }
    }
    // 1.1 - Report starvation, and settlements that died out
    for (int i = 0; i < width; i++)
    {
      for (int j = 0; j < height; j++)
      {
        Tile t = map.get(coordinates[i][j]);
        if (t.getStarvedLastTick() > 0)
        {
          logEvent(String.format("%d starved to death at %s (%d left, %d bread)", t.getStarvedLastTick(),
            coordinates[i][j], t.getPopulation().getPopulation(), t.getResourceQuantity(Resource.BREAD)));
        }
      }
    }
    for (Coordinate s : new ArrayList<Coordinate>(settlements))
    {
      if (map.get(s).getPopulation().getPopulation() == 0)
      {
        settlements.remove(s);
        logEvent("The settlement at " + s + " has died out");
      }
    }
    // 1.1.1 - At the end of each year, how each settlement's people fared
    if (Sim.getWeekOfYear() == Sim.WEEKS_PER_YEAR - 1)
    {
      for (Settlement g : settlement_groups)
      {
        int[] total = new int[3];
        int adults = 0, children = 0;
        for (Tile t : g.getTiles())
        {
          Population pop = t.getPopulation();
          int[] counts = pop.getDemographics().drainCounts();
          for (int k = 0; k < 3; k++) total[k] += counts[k];
          adults += pop.getAdultCount();
          children += pop.getChildCount();
        }
        logEvent(String.format("%s %s year %d: %d born, %d died of age or sickness, %d came of age. Now %d adults "
          + "and %d children on %d tiles", g.getName(), g.getSeat(), Sim.getYear(), total[0], total[1], total[2],
          adults, children, g.getTiles().size()));
      }
      for (String line : trade.drainYear())
      {
        logEvent(line);
      }
    }
    // 1.2 - Events noted by tiles (training started/finished, ...)
    for (int i = 0; i < width; i++)
    {
      for (int j = 0; j < height; j++)
      {
        for (String event : map.get(coordinates[i][j]).drainEvents())
        {
          logEvent(coordinates[i][j] + " " + event);
        }
      }
    }
    // 2 - Stream important events to respective states
    // 2.1 - Each state processes list of Demands and divys up where
    //       to send resources and such
    // 3 - Receive all Orders from States
    LinkedList<Order> super_orders = new LinkedList<Order>();
    for (Map.Entry<Coordinate, State> entry : states.entrySet())
    {
      LinkedList<Order> Orders = new LinkedList<Order>();
      Orders = entry.getValue().transmitOrders();
      while (!(Orders.size() == 0))
      {
        super_orders.addLast(Orders.pop());
      }
    }
    // 4 - Process commands in priority order. 1, 2, etc.
    for (int i = 1; i <= 5; i++)
    {
      super_orders = processOrderByPriority(i, super_orders);
    }
    // NOTE - Random State spawning removed while we focus on a single
    //  autonomous region. Use addState(null, null) to spawn one manually.
    // 5 - Return un-processed orders to their respective origins

    // 5.1 - Infrastructure: upkeep, people over a Tile's cap moving out,
    //  and villages starting to build up a level
    for (Coordinate c : new ArrayList<Coordinate>(settlements))
    {
      payUpkeep(c);
    }
    // (Neighbouring settled tiles are one settlement with shared stores, so
    //  shareFood isn't needed any more)
    postFoodOrders();
    for (Coordinate c : new ArrayList<Coordinate>(settlements))
    {
      overflow(c);
    }
    for (Coordinate c : new ArrayList<Coordinate>(settlements))
    {
      startConstruction(c);
    }

    // 6 - Projects plan next week's work: production orders, training,
    //  gathering. Orders are rebuilt from scratch each week.
    for (Project p : projects)
    {
      if (p.isActive()) getTile(p.getHome()).clearProductionOrders();
    }
    for (Project p : new ArrayList<Project>(projects))
    {
      p.update(this);
    }
    // Upkeep materials that have to be made (TOOLS, BRICK, ...) are ordered
    //  after the projects, which rebuild their Tile's orders from scratch
    for (Coordinate c : new ArrayList<Coordinate>(settlements))
    {
      orderUpkeepCrafting(c);
    }

    // 6.0.1 - Trade: orders posted this week (projects, upkeep, food) are
    //  filled from settlements nearby; then settlements that have run out
    //  of something nobody nearby sells send expeditions to find it
    trade.step(this);
    resourceExpeditions();

    // 6.1 - Expeditions travel, scout, and found settlements
    for (Expedition e : new ArrayList<Expedition>(expeditions))
    {
      e.update(this);
    }

    // 6.2 - Tiles settled or emptied this week join or leave settlements
    regroup();

    // 7 - One week has passed
    Sim.advance();
  }

  // Just test stuff
  public static void main(String[] args)
  {
    int passes = 0;
    TileManager manager = new TileManager(10, 10);
    Coordinate center = new Coordinate(5, 5);
    Coordinate neighbor_E = new Coordinate(5, 6);
    Tile tile = manager.getTile(center);
    Population p = tile.getPopulation();
    // Setup population stuffs
    p.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 1000);

    tile.printTile();
    // tile.printNeighbors();
    manager.getTile(neighbor_E).printTile();
    // manager.getTile(neighbor_E).printNeighbors();

    State s = new State(1, manager, StateType.KINGDOM);
    manager.consumeTile(s, center);
    manager.printStateCoordinates(s);
    Order move_100_wheat = new Order(s, 1, center, neighbor_E, Resource.WHEAT, 100);
    move_100_wheat.getOrderOrigin().print();
    move_100_wheat.getOrderTarget().print();
    s.addOrder(move_100_wheat);

    manager.update();
    // manager.getTile(center).printTile();
    // manager.getTile(neighbor_E).printTile();

    manager.consumeTile(s, neighbor_E);
    manager.printStateCoordinates(s);
    s.addOrder(move_100_wheat);
    manager.update();
    manager.getTile(center).printTile();
    manager.getTile(neighbor_E).printTile();

    // Test MOVE POPULATION case
    Tile east_tile = manager.getTile(neighbor_E);
    Population p2 = east_tile.getPopulation();
    Population move_100_humans = new Population();
    move_100_humans.pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), 250);
    Order move_100_human_peasants = new Order(s, 1, center, neighbor_E, move_100_humans);
    s.addOrder(move_100_human_peasants);
    manager.update();
    tile.printTile();
    east_tile.printTile();
    // p2.pushCreature()

    // Test shortest path algorithm
    System.out.println("===== BEGIN SHORTEST PATH TEST =====");
    int n_x_n = 50;
    TileManager manager_2 = new TileManager(n_x_n, n_x_n, "bin/maps/shortest_path.png");
    // The construction of the map where G is grassland and M is mountain.
    // G G G G G
    // M M M G G
    // G M G G M
    // G M G M M
    // G G G G G
    Path man_2_path = manager_2.findShortestPath(new Coordinate(0,0), new Coordinate(49,49));
    System.out.println("Path len  = " + man_2_path.getPath().size());
    Iterator<Direction> iter = man_2_path.getPath().iterator();
    while (iter.hasNext())
    {
      System.out.print(iter.next() + " ");
    } System.out.println("\n");

    manager_2.travelPath(man_2_path, p);
    man_2_path = manager_2.findShortestPath(new Coordinate(0,0), new Coordinate(49,49));
    System.out.println("Path len  = " + man_2_path.getPath().size());
    iter = man_2_path.getPath().iterator();
    while (iter.hasNext())
    {
      System.out.print(iter.next() + " ");
    } System.out.println("\n");

    manager_2.travelPath(man_2_path, p);
    manager_2.travelPath(man_2_path, p);
    manager_2.travelPath(man_2_path, p);
    manager_2.travelPath(man_2_path, p);
    man_2_path = manager_2.findShortestPath(new Coordinate(0,0), new Coordinate(49,49));
    System.out.println("Path len  = " + man_2_path.getPath().size());
    iter = man_2_path.getPath().iterator();
    while (iter.hasNext())
    {
      System.out.print(iter.next() + " ");
    } System.out.println("\n");

    System.out.println(man_2_path.verifyPath());
    System.out.println(man_2_path.verifyPath());
    System.out.println(manager_2.addPath(man_2_path));

    man_2_path = manager_2.findShortestPath(new Coordinate(20,10), new Coordinate(49,49));
    System.out.println("Path len  = " + man_2_path.getPath().size());
    iter = man_2_path.getPath().iterator();
    while (iter.hasNext())
    {
      System.out.print(iter.next() + " ");
    } System.out.println("\n");

    System.out.println("TESTS PASSED : [" + passes + "/7]");
  }
}
