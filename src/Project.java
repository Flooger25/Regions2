import java.util.*;

// A settlement working towards a goal: outfitting an expedition, or
//  building its infrastructure up a level (Kind.INFRASTRUCTURE, see the end
//  of this comment).
//
// An expedition order needs (see the constructor):
//  - People: SCOUTs (rangers who survey), GUARDs (who fight), and settlers
//  - Kit: BREAD for the trip, one TOOLS each, and WEAPONS for each GUARD
//
// Every week the project's planner (update) works through what's missing:
//  1. CLAIM what's already in stock so it isn't used for something else.
//     BREAD is only taken beyond FOOD_BUFFER_WEEKS of the village's needs.
//  2. TRAIN missing SCOUTs and GUARDs from spare workers (Training.path).
//  3. BUY: post buy orders (see Trade) for what can't be gathered,
//     harvested or made here. Settlements nearby sell what they have spare.
//  4. MAKE what nobody sells. Pick the cheapest recipe that can actually be
//     made here, order it from its makers, and repeat for its inputs. A
//     missing maker is trained.
//  5. GATHER raw materials: free LABORERs collect what's lying on tiles
//     within GATHER_RADIUS (the 5x5 area), up to GATHER_PER_LABORER_PER_WEEK.
//     When that won't be enough and this land can be worked for it (e.g.
//     STONE on hills), HARVESTERS_WANTED miners or lumberjacks are trained
//     to produce it every week instead.
//  6. When everything is ready, launch (or wait to be told, if auto_launch
//     is off).
// Food comes first: FARMERs and MILLERs are never taken for training, and
//  the village always keeps FOOD_BUFFER_WEEKS of BREAD.
//
// Infrastructure projects get their materials the same way (claim, buy,
//  make, gather), then a construction crew puts in the worker-weeks of
//  labor (Infrastructure.labor). The crew is set aside from their jobs for
//  the next week. Spare workers go first; FARMERs and HUNTERs only join if
//  the village has CREW_FOOD_WEEKS of food stored and nobody starved. When
//  the work is done the materials are used up and the level goes up.
public class Project implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  public enum Kind
  {
    EXPEDITION,      // Outfit and send settlers
    INFRASTRUCTURE   // Build the home Tile up a level
  }

  public enum Status
  {
    PREPARING,  // Gathering what's needed
    READY,      // Everything is ready, waiting for the order to launch
    LAUNCHED,   // The expedition has left (finished)
    COMPLETED,  // The construction is finished (finished)
    CANCELLED   // Called off (finished)
  }

  // Weeks of BREAD the village always keeps for itself
  public static final int FOOD_BUFFER_WEEKS = 2;
  // Units of raw material one LABORER can gather in a week
  public static final int GATHER_PER_LABORER_PER_WEEK = 2;
  // How far from home laborers gather: the 5x5 area around the village
  public static final int GATHER_RADIUS = SiteScore.RADIUS;
  // How deep the planner follows recipes into their inputs
  public static final int MAX_PLAN_DEPTH = 6;
  // Construction crews: at most this share of the village's adults...
  public static final double CREW_SHARE = 0.2;
  // ...and food workers only join if this many weeks of food are stored.
  //  The same goes for training and gathering: a village with no spare
  //  workers (e.g. a hamlet of farmers) may use its FARMERs and HUNTERs
  //  once it has this much food put by.
  public static final int CREW_FOOD_WEEKS = 8;
  // Weeks of food enough for farmers to help build level 1
  public static final int FIRST_LEVEL_FOOD_WEEKS = 3;
  // Food workers who can be spared when the village is well fed
  public static final List<Occupation> FOOD_WORKERS = Collections.unmodifiableList(Arrays.asList(
    Occupation.FARMER, Occupation.HUNTER));

  private final Kind kind;
  // EXPEDITION: a resource the new settlement should produce (e.g. STONE
  //  when home has run out of it), or null for an ordinary new village
  private final Resource goal;
  // Miners/lumberjacks a project wants when it relies on harvesting
  public static final int HARVESTERS_WANTED = 2;
  // INFRASTRUCTURE: the level being built, and worker-weeks done so far
  public final int target_level;
  private int labor_done = 0;

  private final int id;
  private final String name;
  private final Coordinate home;
  private final boolean auto_launch;
  public final int scouts;
  public final int guards;
  public final int settlers;
  // Children who come along with the settlers' families
  public final int children;
  public final int supply_weeks;
  private Status status = Status.PREPARING;
  private int weeks_preparing = 0;
  // Kit needed, and what has been claimed for it so far
  private final Map<Resource, Integer> kit = new EnumMap<Resource, Integer>(Resource.class);
  private final Map<Resource, Integer> store = new EnumMap<Resource, Integer>(Resource.class);
  // Posted buy orders (nobody sells yet)
  private final Map<Resource, Integer> buy_orders = new EnumMap<Resource, Integer>(Resource.class);
  private Expedition expedition = null;

  // This week's plan, for display, and messages already logged
  private final ArrayList<String> report = new ArrayList<String>();
  private final Set<String> announced = new HashSet<String>();

  // Used while planning
  private Map<Resource, Integer> allocated;
  private Map<Resource, Integer> gather_needs;
  private ArrayList<String> blocked;

  public Project(int id, Coordinate home, int scouts, int guards, int settlers, int supply_weeks, boolean auto_launch)
  {
    this(id, home, scouts, guards, settlers, 0, supply_weeks, auto_launch);
  }

  public Project(int id, Coordinate home, int scouts, int guards, int settlers, int children, int supply_weeks,
                 boolean auto_launch)
  {
    this(id, home, scouts, guards, settlers, children, supply_weeks, auto_launch, null);
  }

  public Project(int id, Coordinate home, int scouts, int guards, int settlers, int children, int supply_weeks,
                 boolean auto_launch, Resource goal)
  {
    this.id = id;
    this.goal = goal;
    this.kind = Kind.EXPEDITION;
    this.target_level = 0;
    this.name = "Project #" + id;
    this.home = home;
    this.scouts = scouts;
    this.guards = guards;
    this.settlers = settlers;
    this.children = children;
    this.supply_weeks = supply_weeks;
    this.auto_launch = auto_launch;
    int people = scouts + guards + settlers;
    // Everyone eats, children included. Extra is packed for what spoils on
    //  the road (Food.provisions).
    kit.put(Resource.BREAD, Food.provisions(Resource.BREAD, (people + children) * Population.BREAD_PER_WEEK,
      supply_weeks));
    // One tool each; guards also need a weapon
    kit.put(Resource.TOOLS, people);
    if (guards > 0) kit.put(Resource.WEAPONS, guards);
  }

  // Build the Tile at 'home' up to infrastructure 'target_level'
  public Project(int id, Coordinate home, int target_level)
  {
    this.id = id;
    this.goal = null;
    this.kind = Kind.INFRASTRUCTURE;
    this.target_level = target_level;
    this.name = "Project #" + id;
    this.home = home;
    this.scouts = 0;
    this.guards = 0;
    this.settlers = 0;
    this.children = 0;
    this.supply_weeks = 0;
    this.auto_launch = true;
    kit.putAll(Infrastructure.materials(target_level));
  }

  // Whether 't' has enough food put by to spare food workers (see
  //  CREW_FOOD_WEEKS), counting only food not claimed by projects
  public static boolean wellFed(Tile t)
  {
    return t.getStarvedLastTick() == 0
        && Food.total(t) >= t.getPopulation().getBreadNeededPerWeek() * CREW_FOOD_WEEKS;
  }

  // Who may be trained or sent gathering at 't': spare workers, then food
  //  workers if the village is well fed
  private static List<Occupation> trainingSources(Tile t)
  {
    List<Occupation> out = new ArrayList<Occupation>(Training.SPARE_WORKERS);
    if (wellFed(t)) out.addAll(FOOD_WORKERS);
    return out;
  }

  // Why nobody at 't' can be set aside for training, for display
  private static String whyNoTrainees(Tile t)
  {
    int need = Math.max(1, t.getPopulation().getBreadNeededPerWeek());
    String food = String.format("%.1f of %d weeks", (double)Food.total(t) / need, CREW_FOOD_WEEKS);
    if (wellFed(t))
    {
      return "no spare laborers, peasants, farmers or hunters";
    }
    if (t.getStarvedLastTick() > 0)
    {
      return "no spare laborers or peasants, and people are starving, so no farmers can be spared";
    }
    return "no spare laborers or peasants, and too little food put by to spare farmers (" + food + ")";
  }

  public Kind getKind() { return kind; }
  public Resource getGoal() { return goal; }

  // The job that harvests raw resource 'r' on 't''s land, or null
  public static Occupation harvesterFor(Tile t, Resource r)
  {
    if (r == null || Recipe.isCrafted(r)) return null;
    if (!OccupationManager.isHarvestableOn(r, t.getTileType())) return null;
    for (Map.Entry<Occupation, Map<Resource, Integer>> h : OccupationManager.base_harvest_rates.entrySet())
    {
      if (h.getKey() == Occupation.FARMER) continue;  // farmers grow food, not materials
      if (h.getValue().containsKey(r) && Tile.isOccupationValidOn(h.getKey(), t.getTileType()))
      {
        return h.getKey();
      }
    }
    return null;
  }
  public int getLaborDone() { return labor_done; }
  public int getLaborNeeded() { return Infrastructure.labor(target_level); }
  public int getId() { return id; }
  public String getName() { return name; }
  public Coordinate getHome() { return home; }
  public Status getStatus() { return status; }
  public boolean getAutoLaunch() { return auto_launch; }
  public int getWeeksPreparing() { return weeks_preparing; }
  public Map<Resource, Integer> getKit() { return kit; }
  public Map<Resource, Integer> getStore() { return store; }
  public Map<Resource, Integer> getBuyOrders() { return buy_orders; }
  public Expedition getExpedition() { return expedition; }
  public List<String> getReport() { return report; }
  public int getPeople() { return scouts + guards + settlers; }

  public boolean isActive()
  {
    return status == Status.PREPARING || status == Status.READY;
  }

  // Log a message the first time only
  private void announce(TileManager tm, String key, String message)
  {
    if (announced.add(key))
    {
      tm.logEvent(name + " at " + home + ": " + message);
    }
  }

  // One week of planning
  public void update(TileManager tm)
  {
    if (!isActive())
    {
      return;
    }
    Tile t = tm.getTile(home);
    if (t.getPopulation().getPopulation() == 0)
    {
      cancel(tm, "the village died out");
      return;
    }
    weeks_preparing++;
    report.clear();
    // Anyone set aside last week goes back to work; this week's plan sets
    //  aside whoever it needs again
    t.releaseReserved(name);
    allocated = new EnumMap<Resource, Integer>(Resource.class);
    gather_needs = new EnumMap<Resource, Integer>(Resource.class);
    blocked = new ArrayList<String>();

    // Bread set aside spoils like any other
    if (stored(Resource.BREAD) > 0)
    {
      store.put(Resource.BREAD, stored(Resource.BREAD) - Food.spoiled(Resource.BREAD, stored(Resource.BREAD)));
    }

    // [1] Claim what's in stock (leaving what waiting trainees need)
    Map<Resource, Integer> training_needs = t.getTrainingMaterialsNeeded();
    for (Map.Entry<Resource, Integer> k : kit.entrySet())
    {
      Resource r = k.getKey();
      int want = k.getValue() - stored(r);
      if (want <= 0) continue;
      int spare = t.getResourceQuantity(r) - training_needs.getOrDefault(r, 0);
      if (r == Resource.BREAD)
      {
        spare -= t.getPopulation().getBreadNeededPerWeek() * FOOD_BUFFER_WEEKS;
      }
      int take = Math.max(0, Math.min(want, spare));
      if (take > 0)
      {
        t.extractResource(r, take);
        store.merge(r, take, Integer::sum);
        if (stored(r) >= k.getValue())
        {
          announce(tm, "have " + r, "has all " + k.getValue() + " " + r + " it needs");
        }
      }
    }

    // [2] Train the people the expedition needs
    if (kind == Kind.EXPEDITION)
    {
      planRole(tm, t, Occupation.SCOUT, scouts);
      planRole(tm, t, Occupation.GUARD, guards);
    }

    // [3] Buy orders are posted while planning (step [4]): for whatever
    //  can't be gathered, harvested or made here
    buy_orders.clear();

    // [4] Make what's missing: kit not yet claimed, and materials waiting
    //  trainees need that aren't in stock
    for (Map.Entry<Resource, Integer> k : kit.entrySet())
    {
      Resource r = k.getKey();
      int missing = k.getValue() - stored(r);
      if (missing > 0 && r != Resource.BREAD)
      {
        plan(tm, t, r, missing, 0, true);
      }
    }
    for (Map.Entry<Resource, Integer> m : t.getTrainingMaterialsNeeded().entrySet())
    {
      int missing = m.getValue() - t.getResourceQuantity(m.getKey());
      if (missing > 0)
      {
        plan(tm, t, m.getKey(), missing, 0, true);
      }
    }

    // [5] Gather raw materials from the area around the village. Free
    //  laborers do it; a village without any sends a small crew instead.
    int laborers_free = Math.max(0, t.getAvailable(Occupation.LABORER) - t.getLaborersOnFood());
    gather(tm, t);
    boolean still_needed = false;
    for (int v : gather_needs.values()) if (v > 0) still_needed = true;
    if (still_needed && laborers_free == 0)
    {
      int max_crew = Math.max(1, (int)Math.floor(t.getPopulation().getAdultCount() * CREW_SHARE));
      int crew = t.reserveWorkers(name, max_crew, wellFed(t));
      gatherWith(tm, t, crew, "workers sent out");
    }

    // [6] Build (infrastructure), or check whether the expedition is ready
    if (kind == Kind.INFRASTRUCTURE)
    {
      build(tm, t);
      writeReport(tm, t);
      return;
    }
    writeReport(tm, t);
    boolean ready = isReady(t);
    if (ready && status == Status.PREPARING)
    {
      status = Status.READY;
      if (!auto_launch)
      {
        tm.logEvent(name + " at " + home + ": the expedition is ready after " + weeks_preparing
          + " weeks. Waiting for the order to launch.");
      }
    }
    else if (!ready && status == Status.READY)
    {
      // e.g. someone died; keep preparing
      status = Status.PREPARING;
    }
    if (status == Status.READY && auto_launch)
    {
      launch(tm);
    }
  }

  private int stored(Resource r)
  {
    return store.getOrDefault(r, 0);
  }

  // People who could go as settlers: farmers, laborers, peasants not in training
  private static int settlersAvailable(Tile t)
  {
    return t.getAvailable(Occupation.FARMER) + t.getAvailable(Occupation.LABORER)
         + t.getAvailable(Occupation.PEASANT);
  }

  // Whether every material has been claimed
  private boolean haveMaterials()
  {
    for (Map.Entry<Resource, Integer> k : kit.entrySet())
    {
      if (stored(k.getKey()) < k.getValue()) return false;
    }
    return true;
  }

  // One week of construction: once the materials are in, a crew is set
  //  aside to work next week, and their labor counts now. Finished when
  //  enough worker-weeks are in.
  private void build(TileManager tm, Tile t)
  {
    int max_crew = Math.max(1, (int)Math.floor(t.getPopulation().getAdultCount() * CREW_SHARE));
    // Food workers join the crew if the village is well fed, or (for its
    //  first level) just not going hungry: a small village that never had 8
    //  weeks of food put by could otherwise never build level 1, and so
    //  never get the output it needed to put the food by
    boolean fed = wellFed(t) || (target_level == 1 && t.getStarvedLastTick() == 0
                  && Food.total(t) >= t.getPopulation().getBreadNeededPerWeek() * FIRST_LEVEL_FOOD_WEEKS);
    if (!haveMaterials())
    {
      // Still gathering (step [5])
      return;
    }
    List<Coordinate> ring = Infrastructure.ringBlockers(tm, home, target_level);
    if (!ring.isEmpty())
    {
      blocked.add("Neighbours below infrastructure " + (target_level - 1) + ": " + ring);
      return;
    }
    int remaining = getLaborNeeded() - labor_done;
    if (remaining > 0)
    {
      int crew = t.reserveWorkers(name, Math.min(max_crew, remaining), fed);
      labor_done += crew;
      if (crew == 0)
      {
        blocked.add("Nobody can be spared to build");
      }
      else
      {
        announce(tm, "building", "materials are in; construction has started");
      }
    }
    if (labor_done >= getLaborNeeded())
    {
      t.releaseReserved(name);
      store.clear();
      t.setInfrastructureLevel(target_level);
      status = Status.COMPLETED;
      tm.logEvent(name + " at " + home + ": built up to infrastructure " + target_level + " after "
        + weeks_preparing + " weeks (" + labor_done + " worker-weeks)");
    }
  }

  public boolean isReady(Tile t)
  {
    if (kind == Kind.INFRASTRUCTURE)
    {
      return haveMaterials() && labor_done >= getLaborNeeded();
    }
    for (Map.Entry<Resource, Integer> k : kit.entrySet())
    {
      if (stored(k.getKey()) < k.getValue()) return false;
    }
    return t.getAvailable(Occupation.SCOUT) >= scouts
        && t.getAvailable(Occupation.GUARD) >= guards
        && settlersAvailable(t) >= settlers;
  }

  // Make sure 'n' of 'role' exist or are being trained
  private void planRole(TileManager tm, Tile t, Occupation role, int n)
  {
    int missing = n - t.getAvailable(role) - t.getInTraining(role, name);
    if (missing > 0 && train(tm, t, role, missing) == 0)
    {
      blocked.add("Nobody can be trained as " + role + ": " + whyNoTrainees(t));
    }
  }

  // Start training up to 'n' people as 'goal', from spare workers, quickest
  //  path first. Returns how many were set aside.
  private int train(TileManager tm, Tile t, Occupation goal, int n)
  {
    return trainWorkers(t, name, goal, n);
  }

  // Start training up to 'n' people at 't' as 'goal' for 'owner', from
  //  spare workers (or food workers if well fed), quickest path first.
  //  Returns how many were set aside.
  public static int trainWorkers(Tile t, String owner, Occupation goal, int n)
  {
    int started = 0;
    while (started < n)
    {
      Occupation best = null;
      List<Occupation> best_path = null;
      for (Occupation source : trainingSources(t))
      {
        // Food workers only if no spare worker can be trained for this
        if (best != null && FOOD_WORKERS.contains(source) && !FOOD_WORKERS.contains(best)) break;
        int free = t.getAvailable(source);
        if (source == Occupation.LABORER) free -= t.getLaborersOnFood();
        if (free <= 0) continue;
        List<Occupation> path = Training.path(source, goal);
        if (path == null || path.isEmpty()) continue;
        if (best_path == null || Training.weeks(path) < Training.weeks(best_path))
        {
          best = source;
          best_path = path;
        }
      }
      if (best == null)
      {
        break;
      }
      int free = t.getAvailable(best) - (best == Occupation.LABORER ? t.getLaborersOnFood() : 0);
      int k = t.startTraining(owner, best, best_path, Math.min(n - started, free));
      if (k <= 0) break;
      started += k;
    }
    return started;
  }

  // Plan how to get 'qty' more of 'r'. 'top' means stock has already been
  //  counted (kit claimed, training materials checked).
  private void plan(TileManager tm, Tile t, Resource r, int qty, int depth, boolean top)
  {
    if (!top)
    {
      int free = Math.max(0, t.getResourceQuantity(r) - allocated.getOrDefault(r, 0));
      int use = Math.min(free, qty);
      allocated.merge(r, use, Integer::sum);
      qty -= use;
    }
    if (qty <= 0)
    {
      return;
    }
    if (!Recipe.isCrafted(r))
    {
      // Raw material: gathered from the land around while it lasts...
      gather_needs.merge(r, qty, Integer::sum);
      int lying_around = gatherableAround(tm, r);
      if (lying_around >= qty) return;
      // ...then harvested by miners or lumberjacks if this land allows...
      Occupation job = harvesterFor(t, r);
      if (job != null)
      {
        int have = t.getAvailable(job) + t.getInTraining(job, null);
        if (have < HARVESTERS_WANTED && train(tm, t, job, HARVESTERS_WANTED - have) > 0)
        {
          announce(tm, "harvest " + r, "the " + r + " lying around won't be enough; training "
            + job + "s to produce it here");
        }
        return;
      }
      // ...otherwise bought from a settlement nearby (see Trade)
      postOrder(tm, r, qty - lying_around);
      if (!rawObtainable(tm, t, r))
      {
        blocked.add("No " + r + " within reach, nobody here can harvest it, and nobody nearby sells it");
      }
      return;
    }
    if (depth >= MAX_PLAN_DEPTH)
    {
      blocked.add("Too many steps to make " + r);
      return;
    }
    // Cheapest recipe that can actually be made here (see recipeCost)
    Recipe choice = null;
    for (Recipe recipe : Recipe.forProduct(r))
    {
      if (recipeObtainable(tm, t, recipe, depth)
          && (choice == null || recipeCost(t, recipe) < recipeCost(t, choice)))
      {
        choice = recipe;
      }
    }
    if (choice == null)
    {
      // Buy it instead, if anyone nearby sells it
      postOrder(tm, r, qty);
      if (!Trade.producedNearby(tm, home, r))
      {
        blocked.add("Can't make " + r + " here: " + whyNot(tm, t, r));
      }
      return;
    }
    int batch = choice.batchSize();
    int products = ((qty + batch - 1) / batch) * batch;
    // Inputs first, so makers turn them into the product in the same week
    for (Map.Entry<Resource, Double> in : choice.inputs.entrySet())
    {
      plan(tm, t, in.getKey(), (int)Math.ceil(in.getValue() * products - 1e-9), depth + 1, false);
    }
    t.addProductionOrder(choice, qty);
    announce(tm, "make " + choice.name, "ordered " + choice.name + " for " + r + " (" + choice + ")");
    // Someone has to make it
    if (t.getAvailable(choice.maker) + t.getInTraining(choice.maker, null) == 0)
    {
      if (train(tm, t, choice.maker, 1) == 0)
      {
        blocked.add("Nobody can be trained as " + choice.maker + " to make " + r + ": " + whyNoTrainees(t));
      }
    }
  }

  // How costly a recipe is to use here: the raw materials in one product,
  //  plus the weeks it would take to train a maker if there isn't one. A
  //  week of training outweighs any recipe's materials, so a recipe whose
  //  maker is already here (or quickest to train) wins.
  private double recipeCost(Tile t, Recipe recipe)
  {
    double cost = recipe.rawCostPerProduct();
    if (t.getAvailable(recipe.maker) + t.getInTraining(recipe.maker, null) == 0)
    {
      int weeks = Integer.MAX_VALUE;
      for (Occupation source : trainingSources(t))
      {
        List<Occupation> path = Training.path(source, recipe.maker);
        if (path != null && !path.isEmpty()) weeks = Math.min(weeks, Training.weeks(path));
      }
      cost += (weeks == Integer.MAX_VALUE ? 1000 : weeks) * TRAINING_WEEK_COST;
    }
    return cost;
  }

  // How a week of training compares to raw materials when picking a recipe
  public static final double TRAINING_WEEK_COST = 10.0;

  // Whether 'recipe' could be made here: its maker exists or can be trained,
  //  and all of its inputs can be had
  private boolean recipeObtainable(TileManager tm, Tile t, Recipe recipe, int depth)
  {
    if (depth >= MAX_PLAN_DEPTH) return false;
    if (!canStaff(t, recipe.maker)) return false;
    for (Resource in : recipe.inputs.keySet())
    {
      if (t.getResourceQuantity(in) > 0) continue;
      if (Recipe.isCrafted(in))
      {
        boolean any = false;
        for (Recipe sub : Recipe.forProduct(in))
        {
          if (recipeObtainable(tm, t, sub, depth + 1)) any = true;
        }
        if (!any) return false;
      }
      else if (!rawObtainable(tm, t, in))
      {
        return false;
      }
    }
    return true;
  }

  // Whether Occupation 'o' exists here or someone could be trained into it
  private boolean canStaff(Tile t, Occupation o)
  {
    if (t.getAvailable(o) + t.getInTraining(o, null) > 0) return true;
    for (Occupation source : trainingSources(t))
    {
      if (t.getAvailable(source) > 0 && Training.path(source, o) != null) return true;
    }
    return false;
  }

  // Whether raw resource 'r' is on the village tile, lying around within
  //  reach, or harvested by someone here
  // Post a buy order for 'qty' of 'r' (see Trade)
  private void postOrder(TileManager tm, Resource r, int qty)
  {
    if (qty <= 0 || !Trade.tradable(r)) return;
    tm.getTrade().post(home, r, qty);
    buy_orders.merge(r, qty, Integer::sum);
    announce(tm, "buy " + r, "posted a buy order for " + qty + " " + r + " (it can't be gathered or made here)");
  }

  private boolean rawObtainable(TileManager tm, Tile t, Resource r)
  {
    if (t.getResourceQuantity(r) > 0) return true;
    if (gatherableAround(tm, r) > 0) return true;
    if (harvesterFor(t, r) != null) return true;
    if (Trade.producedNearby(tm, home, r)) return true;
    for (Map.Entry<Occupation, Map<Resource, Integer>> h : OccupationManager.base_harvest_rates.entrySet())
    {
      if (h.getValue().containsKey(r) && t.getAvailable(h.getKey()) > 0
          && Tile.isOccupationValidOn(h.getKey(), t.getTileType())
          && OccupationManager.isHarvestableOn(r, t.getTileType()))
      {
        return true;
      }
    }
    return false;
  }

  // A short reason why 'r' can't be made, for display
  private String whyNot(TileManager tm, Tile t, Resource r)
  {
    StringBuilder sb = new StringBuilder();
    for (Recipe recipe : Recipe.forProduct(r))
    {
      if (sb.length() > 0) sb.append("; ");
      sb.append(recipe.name).append(" needs ");
      if (!canStaff(t, recipe.maker))
      {
        sb.append("a ").append(recipe.maker).append(" (").append(whyNoTrainees(t)).append(")");
        continue;
      }
      ArrayList<String> missing = new ArrayList<String>();
      for (Resource in : recipe.inputs.keySet())
      {
        if (t.getResourceQuantity(in) == 0 && !Recipe.isCrafted(in) && !rawObtainable(tm, t, in))
        {
          missing.add(in.name());
        }
      }
      sb.append(missing.isEmpty() ? "inputs that can't be made" : String.join(", ", missing));
    }
    return sb.toString();
  }

  // Tiles laborers may gather from: the 5x5 area around home, nearest
  //  first, not counting home itself or other settlements
  private List<Coordinate> gatherArea(TileManager tm)
  {
    ArrayList<Coordinate> area = new ArrayList<Coordinate>();
    for (int ring = 1; ring <= GATHER_RADIUS; ring++)
    {
      for (int dx = -ring; dx <= ring; dx++)
      {
        for (int dy = -ring; dy <= ring; dy++)
        {
          if (Math.max(Math.abs(dx), Math.abs(dy)) != ring) continue;
          Coordinate c = tm.getCoordinate(home.x + dx, home.y + dy);
          if (c == null || tm.isSettlement(c)) continue;
          area.add(c);
        }
      }
    }
    return area;
  }

  // How much of 'r' is lying on tiles laborers can gather from
  private int gatherableAround(TileManager tm, Resource r)
  {
    int total = 0;
    for (Coordinate c : gatherArea(tm))
    {
      total += tm.getTile(c).getResourceQuantity(r);
    }
    return total;
  }

  // Free laborers collect the raw materials the plan needs
  private void gather(TileManager tm, Tile t)
  {
    gatherWith(tm, t, Math.max(0, t.getAvailable(Occupation.LABORER) - t.getLaborersOnFood()), "laborers");
  }

  // 'gatherers' workers collect raw materials the plan still needs
  private void gatherWith(TileManager tm, Tile t, int gatherers, String who)
  {
    int capacity = gatherers * GATHER_PER_LABORER_PER_WEEK;
    Map<Resource, Integer> gathered = new EnumMap<Resource, Integer>(Resource.class);
    for (Map.Entry<Resource, Integer> need : gather_needs.entrySet())
    {
      Resource r = need.getKey();
      int want = need.getValue();
      for (Coordinate c : gatherArea(tm))
      {
        if (want <= 0 || capacity <= 0) break;
        int got = tm.getTile(c).extractResource(r, Math.min(want, capacity));
        if (got > 0)
        {
          t.addResource(r, got);
          gathered.merge(r, got, Integer::sum);
          want -= got;
          capacity -= got;
        }
      }
      // So a second group gathering this week only picks up what's left
      need.setValue(Math.max(0, want));
    }
    if (!gathered.isEmpty())
    {
      tm.logEvent(name + " at " + home + ": " + gatherers + " " + who + " gathered " + gathered
        + " from the surrounding land");
      report.add("Gathered this week: " + gathered);
    }
  }

  private void writeReport(TileManager tm, Tile t)
  {
    ArrayList<String> lines = new ArrayList<String>();
    for (Map.Entry<Resource, Integer> k : kit.entrySet())
    {
      lines.add(String.format("%s: %d / %d", k.getKey(), stored(k.getKey()), k.getValue()));
    }
    if (kind == Kind.INFRASTRUCTURE)
    {
      int crew = 0;
      for (int n : t.getReservedBy(name).values()) crew += n;
      lines.add(String.format("Labor: %d / %d worker-weeks (%d at work)", labor_done, getLaborNeeded(), crew));
    }
    else
    {
    lines.add(String.format("SCOUT: %d / %d (%d training)", t.getAvailable(Occupation.SCOUT), scouts,
      t.getInTraining(Occupation.SCOUT, name)));
    lines.add(String.format("GUARD: %d / %d (%d training)", t.getAvailable(Occupation.GUARD), guards,
      t.getInTraining(Occupation.GUARD, name)));
    lines.add(String.format("Settlers: %d / %d available", Math.min(settlersAvailable(t), settlers), settlers));
    if (children > 0)
    {
      lines.add(String.format("Families: %d children coming along (%d at home)", children,
        t.getPopulation().getChildCount()));
    }
    }
    for (Map.Entry<Recipe, Integer> o : t.getProductionOrders().entrySet())
    {
      if (o.getValue() > 0) lines.add("Making: " + o.getValue() + " " + o.getKey().product + " (" + o.getKey().name + ")");
    }
    if (!gather_needs.isEmpty())
    {
      lines.add("Needs gathered: " + gather_needs);
    }
    for (Map.Entry<Resource, Integer> b : buy_orders.entrySet())
    {
      lines.add(String.format("Buying: %d %s (%d on the way)", b.getValue(), b.getKey(),
        tm.getTrade().inTransit(home, b.getKey())));
    }
    if (goal != null)
    {
      lines.add("Goal: find land to produce " + goal);
    }
    for (String b : blocked)
    {
      lines.add("BLOCKED: " + b);
      announce(tm, "blocked " + b, "blocked: " + b);
    }
    report.addAll(0, lines);
  }

  // Send the expedition with everything gathered for it
  public Expedition launch(TileManager tm)
  {
    if (!isActive() || !isReady(tm.getTile(home)))
    {
      tm.logEvent(name + " at " + home + " isn't ready to launch yet");
      return null;
    }
    tm.getTile(home).releaseReserved(name);
    expedition = tm.launchOutfittedExpedition(this);
    if (expedition != null)
    {
      status = Status.LAUNCHED;
      returnStore(tm);
    }
    return expedition;
  }

  // Take kit out of the store for the expedition
  public int takeFromStore(Resource r, int n)
  {
    int take = Math.min(n, stored(r));
    store.put(r, stored(r) - take);
    return take;
  }

  public void cancel(TileManager tm, String reason)
  {
    if (!isActive()) return;
    status = Status.CANCELLED;
    returnStore(tm);
    // Trainees stop where they are, and the crew goes back to work
    Tile t = tm.getTile(home);
    t.releaseReserved(name);
    t.getTraining().removeIf(b -> name.equals(b.owner));
    tm.logEvent(name + " at " + home + " was cancelled: " + reason);
  }

  // Put anything still claimed back into the village's stock
  private void returnStore(TileManager tm)
  {
    Tile t = tm.getTile(home);
    for (Map.Entry<Resource, Integer> s : store.entrySet())
    {
      if (s.getValue() > 0) t.addResource(s.getKey(), s.getValue());
    }
    store.clear();
  }

  public String toString()
  {
    if (kind == Kind.INFRASTRUCTURE)
    {
      return String.format("%s at %s: build up to infrastructure %d (%s)", name, home, target_level, status);
    }
    if (goal != null)
    {
      return String.format("%s at %s: expedition to find %s, %d scouts, %d guards, %d settlers (%s)",
        name, home, goal, scouts, guards, settlers, status);
    }
    return String.format("%s at %s: expedition of %d scouts, %d guards, %d settlers, %d children, %d weeks of food (%s)",
      name, home, scouts, guards, settlers, children, supply_weeks, status);
  }
}
