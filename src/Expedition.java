import java.util.*;

// A group sent out from a settlement to find a site and found a new
// settlement there.
//
// Each tick (week) the group:
//  1. Eats its BREAD (one per person per day). Anyone who gets none all week
//     starves to death (Population.starve). BREAD is the only food; there is
//     no foraging.
//  2. Spends up to WEEK_MINUTES of the week moving. Entering a tile costs its
//     travel time, plus SURVEY_MINUTES the first time to survey it. Each tile
//     entered risks every member's life (TileManager.getHazard). Their
//     passing also wears in the road.
//  3. Every surveyed tile is scored as a site (SiteScore). They head for the
//     most promising unsurveyed land they can see, along the safest route.
//  4. Once they've surveyed a site at least as good as their 'aspiration'
//     they go there and found a settlement. Aspiration starts high and drops
//     as supplies and time run out, so a well-supplied group is picky and a
//     desperate one takes what it can get.
public class Expedition implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  public enum Status
  {
    SCOUTING,   // Looking for a site
    SETTLING,   // Found a site, walking to it
    SETTLED,    // Founded a settlement (finished)
    LOST        // Everyone died (finished)
  }

  // Time spent travelling per week: 8 hours a day, 7 days
  public static final double WEEK_MINUTES = 8 * 60 * 7;
  // Time to properly survey a tile the first time it is entered, with one
  //  SCOUT. More scouts survey faster, up to MAX_SURVEYING_SCOUTS.
  public static final double SURVEY_MINUTES = 6 * 60;
  public static final int MAX_SURVEYING_SCOUTS = 3;
  // How far, in tiles, the group can see promising land from where it is:
  //  SIGHT_RADIUS, plus one per SCOUT up to MAX_SCOUT_SIGHT_BONUS
  public static final int SIGHT_RADIUS = 2;
  public static final int MAX_SCOUT_SIGHT_BONUS = 2;
  // Armed GUARDs protect the group: danger is cut by GUARD_PROTECTION for
  //  each armed guard per member, up to MAX_GUARD_PROTECTION. For example
  //  4 armed guards in a group of 20 cut the danger by 3 * 4/20 = 60%.
  public static final double GUARD_PROTECTION = 3.0;
  public static final double MAX_GUARD_PROTECTION = 0.6;
  // Aspiration (minimum SiteScore.total to settle) when fully supplied
  public static final double START_ASPIRATION = 0.75;
  // Lowest aspiration, when out of supplies or time
  public static final double MIN_ASPIRATION = 0.35;
  // After this many weeks they settle at the best site they know
  public static final int MAX_WEEKS = 26;
  // When picking where to explore next: score lost per tile of distance
  //  from where the group is, and score gained per tile further from home
  public static final double DETOUR_PENALTY = 0.02;
  public static final double OUTWARD_BIAS = 0.03;

  private final int id;
  private final Coordinate home;
  private Coordinate position;
  private final Population members;
  private final int starting_members;
  private int bread;
  private final int starting_bread;
  private Status status = Status.SCOUTING;
  private int weeks_out = 0;
  private int deaths = 0;
  private boolean starving = false;

  // Tiles surveyed so far, and the best site among them
  private final Set<Coordinate> surveyed = new HashSet<Coordinate>();
  private SiteScore best_site = null;
  // Where the group is walking to, and the route there
  private Coordinate target = null;
  private LinkedList<Coordinate> route = new LinkedList<Coordinate>();
  // Every tile the group has been on, in order
  private final ArrayList<Coordinate> trail = new ArrayList<Coordinate>();
  // Where they founded their settlement, or null
  private Coordinate founded = null;
  // Tick the settlement was founded (-1 if it hasn't been)
  private long founded_tick = -1;
  // Kit carried besides BREAD (TOOLS, WEAPONS)
  private final Map<Resource, Integer> cargo = new EnumMap<Resource, Integer>(Resource.class);

  public Expedition(int id, Coordinate home, Population members, int bread)
  {
    this(id, home, members, bread, null);
  }

  public Expedition(int id, Coordinate home, Population members, int bread, Map<Resource, Integer> cargo)
  {
    if (cargo != null) this.cargo.putAll(cargo);
    this.id = id;
    this.home = home;
    this.position = home;
    this.members = members;
    this.starting_members = members.getPopulation();
    this.bread = bread;
    this.starting_bread = bread;
    trail.add(home);
  }

  // A resource the new settlement should produce (see SiteScore), or null
  private Resource goal = null;

  public void setGoal(Resource r) { goal = r; }

  // Pull towards the nearest land producing the goal, per tile of progress
  //  (forests and hills can be seen from afar, so the group heads for them)
  public static final double GOAL_PULL = 0.05;
  // The nearest site that could produce the goal (see SiteScore), found
  //  once when the group sets out
  private Coordinate goal_land = null;

  // Nearest tile to 'from' that's a valid site for producing 'goal' within
  //  trading range of 'home', or null
  public static Coordinate nearestGoalSite(TileManager tm, Coordinate home, Coordinate from, Resource goal)
  {
    Coordinate best = null;
    double best_d = Double.MAX_VALUE;
    for (int x = (int)(home.x - Trade.TRADE_RANGE); x <= home.x + Trade.TRADE_RANGE; x++)
    {
      for (int y = (int)(home.y - Trade.TRADE_RANGE); y <= home.y + Trade.TRADE_RANGE; y++)
      {
        Coordinate c = tm.getCoordinate(x, y);
        if (c == null) continue;
        if (!SiteScore.evaluate(tm, c, goal, home).valid) continue;
        double d = from.distance(c);
        if (d < best_d)
        {
          best_d = d;
          best = c;
        }
      }
    }
    return best;
  }
  public Resource getGoal() { return goal; }

  // How good 'c' is as a site for this expedition
  private SiteScore score(TileManager tm, Coordinate c)
  {
    return SiteScore.evaluate(tm, c, goal, home);
  }

  public int getId() { return id; }
  public Coordinate getHome() { return home; }
  public Coordinate getPosition() { return position; }
  public Population getMembers() { return members; }
  public int getStartingMembers() { return starting_members; }
  public int getBread() { return bread; }
  public Map<Resource, Integer> getCargo() { return cargo; }

  // Members who can survey: SCOUTs (ADVENTURERs count too)
  public int getScouts()
  {
    return members.queryNumOfOccupation(Occupation.SCOUT) + members.queryNumOfOccupation(Occupation.ADVENTURER);
  }

  // GUARDs who have a weapon
  public int getArmedGuards()
  {
    return Math.min(members.queryNumOfOccupation(Occupation.GUARD), cargo.getOrDefault(Resource.WEAPONS, 0));
  }

  // Minutes to survey a new tile
  public double getSurveyMinutes()
  {
    return SURVEY_MINUTES / Math.max(1, Math.min(MAX_SURVEYING_SCOUTS, getScouts()));
  }

  // How far the group can see promising land
  public int getSightRadius()
  {
    return SIGHT_RADIUS + Math.min(MAX_SCOUT_SIGHT_BONUS, getScouts());
  }

  // Fraction of the danger of the wilds that armed guards prevent
  public double getGuardProtection()
  {
    int people = members.getPopulation();
    if (people == 0) return 0.0;
    return Math.min(MAX_GUARD_PROTECTION, GUARD_PROTECTION * getArmedGuards() / people);
  }
  public Status getStatus() { return status; }
  public int getWeeksOut() { return weeks_out; }
  // Weeks since it founded a settlement (a huge number if it never did)
  public long getWeeksSinceFounded() { return founded_tick < 0 ? Long.MAX_VALUE : Sim.getTick() - founded_tick; }
  public int getDeaths() { return deaths; }
  public boolean isStarving() { return starving; }
  public SiteScore getBestSite() { return best_site; }
  public Coordinate getTarget() { return target; }
  public ArrayList<Coordinate> getTrail() { return trail; }
  public Coordinate getFounded() { return founded; }
  public Set<Coordinate> getSurveyed() { return surveyed; }

  public boolean isActive()
  {
    return status == Status.SCOUTING || status == Status.SETTLING;
  }

  // Minimum site score the group will settle for right now. Falls from
  //  START_ASPIRATION to MIN_ASPIRATION as supplies or time run out,
  //  whichever is lower.
  public double getAspiration()
  {
    double supplies = starting_bread > 0 ? bread / (double)starting_bread : 0.0;
    double time = 1.0 - weeks_out / (double)MAX_WEEKS;
    double left = Math.max(0.0, Math.min(supplies, time));
    return MIN_ASPIRATION + (START_ASPIRATION - MIN_ASPIRATION) * left;
  }

  // One week on the road
  public void update(TileManager tm)
  {
    if (!isActive())
    {
      return;
    }
    weeks_out++;

    // [1] Eat. Anyone who gets no BREAD all week starves.
    int needed = members.getBreadNeededPerWeek();
    int eaten = Math.min(bread, needed);
    bread -= eaten;
    starving = eaten < needed;
    // What's left spoils a little
    bread -= Food.spoiled(Resource.BREAD, bread);
    int starved = members.starve(eaten);
    if (starved > 0)
    {
      deaths += starved;
      tm.logEvent(String.format("Expedition #%d: %d starved to death near %s (%d of %d left)", id, starved,
        position, members.getPopulation(), starting_members));
    }
    if (members.getPopulation() == 0)
    {
      lose(tm);
      return;
    }

    // [2] Travel for the week
    double minutes = WEEK_MINUTES;
    wild_deaths_unreported = 0;
    // Guard against getting stuck re-planning forever
    for (int steps = 0; steps < 1000 && isActive(); steps++)
    {
      if (route.isEmpty())
      {
        plan(tm);
        if (!isActive() || route.isEmpty())
        {
          break;
        }
      }
      Coordinate next = route.peekFirst();
      double cost = tm.getTile(next).getTravelTime() + (surveyed.contains(next) ? 0.0 : getSurveyMinutes());
      if (Math.abs(next.x - position.x) == 1 && Math.abs(next.y - position.y) == 1)
      {
        cost *= TileManager.hypotenuse;
      }
      if (cost > minutes)
      {
        break;
      }
      minutes -= cost;
      route.pollFirst();
      wild_deaths_unreported += enter(tm, next);
      if (members.getPopulation() == 0)
      {
        lose(tm);
        return;
      }
      if (route.isEmpty() && status == Status.SETTLING && position == target)
      {
        found(tm);
      }
    }
    reportWildDeaths(tm);
  }

  // Deaths on the road this week not yet written to the event log
  private int wild_deaths_unreported = 0;

  // Log this week's deaths on the road, if any. Called at the end of the
  //  week, and before the group settles or is lost so the order reads right.
  private void reportWildDeaths(TileManager tm)
  {
    if (wild_deaths_unreported > 0)
    {
      tm.logEvent(String.format("Expedition #%d lost %d to the wilds near %s (%d of %d left)", id,
        wild_deaths_unreported, position, members.getPopulation(), starting_members));
      wild_deaths_unreported = 0;
    }
  }

  // Everyone has died
  private void lose(TileManager tm)
  {
    reportWildDeaths(tm);
    status = Status.LOST;
    starving = false;
    tm.logEvent("Expedition #" + id + " was lost near " + position + " after " + weeks_out
      + " weeks. All " + starting_members + " died.");
  }

  // Walk into 'c': risk lives, wear the road, survey it. Returns deaths.
  private int enter(TileManager tm, Coordinate c)
  {
    position = c;
    trail.add(c);
    int died = rollDeaths(members, tm.getHazard(c) * (1.0 - getGuardProtection()));
    deaths += died;
    tm.getTile(c).migrate(members.getPopulation());
    if (!surveyed.contains(c))
    {
      surveyed.add(c);
      SiteScore score = score(tm, c);
      if (score.valid && (best_site == null || score.total > best_site.total))
      {
        best_site = score;
      }
    }
    return died;
  }

  // Each member (children too) independently dies with chance 'hazard'.
  //  Returns deaths.
  public static int rollDeaths(Population group, double hazard)
  {
    if (hazard <= 0.0)
    {
      return 0;
    }
    return group.killEach(hazard);
  }

  // Decide where to go next
  private void plan(TileManager tm)
  {
    double aspiration = getAspiration();
    boolean out_of_time = weeks_out >= MAX_WEEKS;
    if (goal != null && goal_land == null)
    {
      goal_land = nearestGoalSite(tm, home, position, goal);
    }
    // Sent for a resource but there's no such land (any more): settle as an
    //  ordinary village rather than wander until the food runs out
    if (goal != null && (goal_land == null || (out_of_time && best_site == null)))
    {
      tm.logEvent(String.format("Expedition #%d found no land within reach of %s that produces %s; it will settle "
        + "wherever is best instead", id, home, goal));
      goal = null;
      goal_land = null;
      best_site = null;
      surveyed.clear();
    }

    // Good enough site found (or out of time): go settle there
    if (best_site != null && (best_site.total >= aspiration || out_of_time))
    {
      // The site may have become unusable since it was surveyed (e.g.
      //  someone else settled nearby), so check again
      SiteScore now = score(tm, best_site.site);
      if (!now.valid)
      {
        best_site = null;
      }
      else
      {
        best_site = now;
        if (position == best_site.site)
        {
          target = position;
          status = Status.SETTLING;
          found(tm);
          return;
        }
        if (setRoute(tm, best_site.site))
        {
          status = Status.SETTLING;
          return;
        }
        // Can't get there any more; forget it and keep looking
        best_site = null;
      }
    }

    // Otherwise explore: head for the most promising unsurveyed land in sight
    status = Status.SCOUTING;
    int sight = getSightRadius();
    for (int radius = sight; radius <= sight * 3; radius += sight)
    {
      Coordinate pick = null;
      double pick_value = -1.0;
      for (int dx = -radius; dx <= radius; dx++)
      {
        for (int dy = -radius; dy <= radius; dy++)
        {
          Coordinate c = tm.getCoordinate(position.x + dx, position.y + dy);
          if (c == null || surveyed.contains(c) || !tm.isWalkable(c.x, c.y))
          {
            continue;
          }
          // Prefer good sites, nearer ones so the group doesn't zig-zag, and
          //  ones further from home so it keeps pushing out into new land
          //  instead of circling when everything nearby looks the same
          double value = score(tm, c).total
                       - DETOUR_PENALTY * position.distance(c)
                       + OUTWARD_BIAS * (home.distance(c) - home.distance(position));
          // Looking for a resource: head for the land that has it
          if (goal_land != null)
          {
            value += GOAL_PULL * (position.distance(goal_land) - c.distance(goal_land));
          }
          if (value > pick_value)
          {
            pick_value = value;
            pick = c;
          }
        }
      }
      if (pick != null && setRoute(tm, pick))
      {
        return;
      }
      if (pick != null)
      {
        // Unreachable; don't consider it again
        surveyed.add(pick);
        return;
      }
    }

    // Nothing left to explore nearby: settle for the best site known, or here
    if (best_site != null && setRoute(tm, best_site.site))
    {
      status = Status.SETTLING;
      return;
    }
    SiteScore here = score(tm, position);
    if (here.valid)
    {
      best_site = here;
      target = position;
      status = Status.SETTLING;
      found(tm);
    }
  }

  private boolean setRoute(TileManager tm, Coordinate to)
  {
    ArrayList<Coordinate> path = tm.findSafestPath(position, to);
    if (path == null || path.isEmpty())
    {
      return false;
    }
    target = to;
    route = new LinkedList<Coordinate>(path);
    return true;
  }

  // Found a settlement where the group stands
  private void found(TileManager tm)
  {
    reportWildDeaths(tm);
    Tile tile = tm.getTile(position);
    Population pop = tile.getPopulation();
    // Score before registering the settlement (which would overlap itself)
    double site_score = score(tm, position).total;
    // Adventurers take up the work this land supports
    Occupation job = jobFor(tile.getTileType());
    int adventurers = members.queryNumOfOccupation(Occupation.ADVENTURER);
    // Sent to produce a resource: half the settlers take up the job that
    //  produces it (e.g. MINERs for STONE). The village keeps them at it
    //  (Tile specialty) and trades what they make for food.
    Occupation specialty = Project.harvesterFor(tile, goal);
    if (specialty != null)
    {
      int settlers = 0;
      for (Occupation o : new Occupation[] { Occupation.FARMER, Occupation.LABORER, Occupation.PEASANT })
      {
        settlers += members.queryNumOfOccupation(o);
      }
      int convert = (settlers + 1) / 2;
      for (Occupation o : new Occupation[] { Occupation.LABORER, Occupation.PEASANT, Occupation.FARMER })
      {
        int n = Math.min(convert, members.queryNumOfOccupation(o));
        if (n > 0)
        {
          members.modifyOccupation(o, specialty, n);
          convert -= n;
        }
      }
      tile.setSpecialty(specialty);
    }
    pop.absorbPopulation(members);
    // Settlers take up the work this land supports. SCOUTs and GUARDs keep
    //  their jobs.
    if (job == Occupation.FARMER)
    {
      for (Occupation o : new Occupation[] { Occupation.LABORER, Occupation.PEASANT })
      {
        int n = members.queryNumOfOccupation(o);
        if (n > 0) pop.modifyOccupation(o, Occupation.FARMER, n);
      }
    }
    // NOTE - A new village has no cleared fields yet (see Tile FIELDS), so
    //  it works out for itself each week whether hunting, farming or milling
    //  feeds it best (Tile.retrainForFood), and clears fields with the tools
    //  it brought.
    if (adventurers > 0)
    {
      pop.modifyOccupation(Occupation.ADVENTURER, job, adventurers);
    }
    tile.addResource(Resource.BREAD, bread);
    // Tools and weapons go into the new village's stock
    for (Map.Entry<Resource, Integer> c : cargo.entrySet())
    {
      tile.addResource(c.getKey(), c.getValue());
    }
    cargo.clear();
    // The new village builds itself up (see Infrastructure)
    tile.setAutoUpgrade(true);
    // Founded first, so the new settlement knows where it came from (and
    //  joins that settlement's State, see TileManager.assignStates)
    founded = position;
    founded_tick = Sim.getTick();
    tm.addSettlement(position);
    status = Status.SETTLED;
    starving = false;
    tm.logEvent(String.format("Expedition #%d founded a settlement at %s (%s, site score %.2f) after %d weeks. "
      + "%d of %d survived.%s", id, position, tile.getTileType().name().toLowerCase(),
      site_score, weeks_out, members.getPopulation(), starting_members,
      specialty != null ? String.format(" It will produce %s (%ss) to trade with %s.", goal, specialty, home) : ""));
    bread = 0;
  }

  // What adventurers become when they settle on terrain 't'
  public static Occupation jobFor(Tile.TileType t)
  {
    if (OccupationManager.isHarvestableOn(Resource.WHEAT, t)) return Occupation.FARMER;
    if (Tile.isOccupationValidOn(Occupation.LUMBERJACK, t)) return Occupation.LUMBERJACK;
    if (Tile.isOccupationValidOn(Occupation.MINER, t)) return Occupation.MINER;
    return Occupation.FARMER;
  }
}
