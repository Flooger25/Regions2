import java.util.*;

// Trade between settlements, run by a central planner. There's no currency
//  yet: goods are bartered at fixed values counted in BREAD (VALUE).
//
// Each week:
//  1. Settlements post buy orders (post) for what they need but can't
//     gather, harvest or make: a project's missing materials, upkeep, or
//     food when they're running short.
//  2. Shipments that have arrived are delivered (deliver).
//  3. Each order is matched with sellers within TRADE_RANGE, nearest first.
//     A seller sells what it has beyond its own needs (surplus).
//  4. The buyer pays in kind: FOOD for goods, or its own spare goods for
//     food. Goods and payment travel TRAVEL_TILES_PER_WEEK.
// Orders are rebuilt every week; what's already on its way is subtracted.
public class Trade implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  // Furthest (straight-line tiles) goods are traded
  public static final double TRADE_RANGE = 15.0;
  // How far a cart gets in a week
  public static final double TRAVEL_TILES_PER_WEEK = 5.0;
  // Weeks of food a seller keeps for itself before selling any
  public static final int FOOD_KEEP_WEEKS = 6;
  // Weeks of food a buyer keeps rather than spending it on goods
  public static final int FOOD_SPEND_KEEP_WEEKS = 3;

  // What one unit is worth, in BREAD. Roughly the bread a worker could have
  //  made in the time it takes to produce it (a miner quarries ~10 stone a
  //  week; a farmer and their share of a miller make ~10 bread).
  public static final Map<Resource, Double> VALUE = new EnumMap<Resource, Double>(Resource.class);
  static
  {
    VALUE.put(Resource.BREAD, 1.0);
    VALUE.put(Resource.MEAT, 1.0);
    VALUE.put(Resource.WHEAT, 0.8);
    VALUE.put(Resource.LOGS, 1.5);
    VALUE.put(Resource.STONE, 1.5);
    VALUE.put(Resource.LUMBER, 0.3);
    VALUE.put(Resource.BRICK, 1.0);
    VALUE.put(Resource.FIBERS, 0.02);
    VALUE.put(Resource.METAL, 5.0);
    VALUE.put(Resource.CHARCOAL, 0.05);
    VALUE.put(Resource.TOOLS, 6.0);
    // Worth more than what goes into them (metal, charcoal, fibers)
    VALUE.put(Resource.WEAPONS, 25.0);
    VALUE.put(Resource.ARMOR, 600.0);
    VALUE.put(Resource.GEMS, 30.0);
    VALUE.put(Resource.LIVESTOCK, 20.0);
    // NOTE - CP (copper) isn't traded until there's a currency
  }

  // Food, in the order a buyer pays with it
  public static final Resource[] FOOD_PAYMENT = { Resource.BREAD, Resource.WHEAT };
  // Goods a buyer of food may pay with (it uses what it has most of first)
  public static final Resource[] GOODS_PAYMENT = {
    Resource.WEAPONS, Resource.TOOLS, Resource.METAL, Resource.STONE, Resource.LOGS, Resource.BRICK,
    Resource.LUMBER };

  public static boolean isFood(Resource r)
  {
    return r == Resource.BREAD || r == Resource.MEAT || r == Resource.WHEAT;
  }

  public static boolean tradable(Resource r)
  {
    return VALUE.containsKey(r);
  }

  // ---------------------------------------------------------------------

  public static class Order implements java.io.Serializable
  {
    private static final long serialVersionUID = 1L;

    public final Coordinate buyer;
    public final Resource resource;
    public int qty;
    public Order(Coordinate buyer, Resource resource, int qty)
    {
      this.buyer = buyer;
      this.resource = resource;
      this.qty = qty;
    }
  }

  public static class Shipment implements java.io.Serializable
  {
    private static final long serialVersionUID = 1L;

    public final Coordinate from;
    public final Coordinate to;
    public final Map<Resource, Integer> goods;
    public final long arrives;
    // The tiles it travels through, 'from' to 'to' (null for carts set out
    //  before carts followed roads: they go straight), and when it set out
    public final List<Coordinate> path;
    public final long set_out;
    public Shipment(Coordinate from, Coordinate to, Map<Resource, Integer> goods, long arrives)
    {
      this(from, to, goods, arrives, null, -1);
    }
    public Shipment(Coordinate from, Coordinate to, Map<Resource, Integer> goods, long arrives, List<Coordinate> path, long set_out)
    {
      this.path = path;
      this.set_out = set_out;
      this.from = from;
      this.to = to;
      this.goods = goods;
      this.arrives = arrives;
    }
  }

  // This week's orders, keyed buyer then resource
  private final Map<Coordinate, Map<Resource, Integer>> orders = new LinkedHashMap<Coordinate, Map<Resource, Integer>>();
  // Last week's orders and what was bought against them (for display)
  private Map<Coordinate, Map<Resource, Integer>> last_orders = new LinkedHashMap<Coordinate, Map<Resource, Integer>>();
  private final ArrayList<Shipment> in_transit = new ArrayList<Shipment>();

  // Carts follow the safest path on foot between two settlements (the one
  //  expeditions take, TileManager.findSafestPath). A trip takes the
  //  minutes to cross each tile on it (Tile.getTravelTime) at
  //  CART_MINUTES_PER_WEEK: on unworn grassland that's TRAVEL_TILES_PER_WEEK
  //  tiles a week; rough land is slower, worn roads faster. Each load wears
  //  the road along its path (Tile.migrate), so busy routes become roads,
  //  which makes them quicker and safer.
  public static final double CART_MINUTES_PER_WEEK =
    TRAVEL_TILES_PER_WEEK * Tile.travelTime(Tile.TileType.GRASSLAND, 1.0, 0);
  // Road use a load adds to each tile it passes: one per this much BREAD
  //  it's worth (a person walking adds one)
  public static final double BREAD_PER_ROAD_USE = 10.0;
  // Weeks a route is kept before its path is worked out again (roads change)
  public static final int ROUTE_REFRESH_WEEKS = 4;

  // A way between two settlements
  public static class Route
  {
    // Tiles from start to end, both included
    public final List<Coordinate> path;
    public final int weeks;
    public final double minutes;
    // Whether it's a path on land (false: no way by land, so straight)
    public final boolean by_land;
    final long found;
    Route(List<Coordinate> path, int weeks, double minutes, boolean by_land, long found)
    {
      this.path = path;
      this.weeks = weeks;
      this.minutes = minutes;
      this.by_land = by_land;
      this.found = found;
    }
  }
  // Routes worked out lately; not saved (worked out again when needed)
  private transient Map<String, Route> routes;

  // The way carts go from 'a' to 'b' now
  public Route route(TileManager tm, Coordinate a, Coordinate b)
  {
    if (routes == null) routes = new HashMap<String, Route>();
    String key = a + ">" + b;
    Route r = routes.get(key);
    if (r != null && Sim.getTick() - r.found < ROUTE_REFRESH_WEEKS && Sim.getTick() >= r.found) return r;
    ArrayList<Coordinate> walk = tm.findSafestPath(a, b);
    List<Coordinate> path = new ArrayList<Coordinate>();
    path.add(a);
    double minutes = 0.0;
    if (walk == null)
    {
      path.add(b);
      minutes = a.distance(b) / TRAVEL_TILES_PER_WEEK * CART_MINUTES_PER_WEEK;
    }
    else
    {
      Coordinate prev = a;
      for (Coordinate c : walk)
      {
        double step = tm.getTile(c).getTravelTime();
        if (c.x != prev.x && c.y != prev.y) step *= Math.sqrt(2.0);
        minutes += step;
        path.add(c);
        prev = c;
      }
    }
    int weeks = (int)Math.max(1, Math.ceil(minutes / CART_MINUTES_PER_WEEK - 1e-9));
    r = new Route(path, weeks, minutes, walk != null, Sim.getTick());
    routes.put(key, r);
    return r;
  }

  // A load worth 'value' wears the road along 'path'
  private static void wear(TileManager tm, List<Coordinate> path, double value)
  {
    int use = (int)Math.max(1, Math.round(value / BREAD_PER_ROAD_USE));
    for (Coordinate c : path) tm.getTile(c).migrate(use);
  }

  // One sale between settlements, kept for HISTORY_WEEKS (for the Trade map)
  public static class Sale implements java.io.Serializable
  {
    private static final long serialVersionUID = 1L;
    public final long tick;
    public final Coordinate from;
    public final Coordinate to;
    public final Resource good;
    public final int qty;
    public final Map<Resource, Integer> payment;
    public Sale(long tick, Coordinate from, Coordinate to, Resource good, int qty, Map<Resource, Integer> payment)
    {
      this.tick = tick;
      this.from = from;
      this.to = to;
      this.good = good;
      this.qty = qty;
      this.payment = payment;
    }
    // What the goods were worth, in BREAD (Trade.VALUE)
    public double value()
    {
      return qty * VALUE.getOrDefault(good, 0.0);
    }
  }
  // Weeks of sales kept
  public static final int HISTORY_WEEKS = 52;
  // Sales in the last HISTORY_WEEKS, oldest first
  private ArrayList<Sale> history = new ArrayList<Sale>();

  public List<Sale> getHistory()
  {
    if (history == null) history = new ArrayList<Sale>();
    return history;
  }
  // Weeks in a row each (buyer, resource) order found no seller at all
  private final Map<String, Integer> unmet_weeks = new HashMap<String, Integer>();
  // This year's totals: "seller>buyer" -> goods sold and payment received
  private final Map<String, Map<Resource, Integer>> year_sold = new TreeMap<String, Map<Resource, Integer>>();
  private final Map<String, Map<Resource, Integer>> year_paid = new TreeMap<String, Map<Resource, Integer>>();
  // Trade routes already announced in the event log
  private final Set<String> announced = new HashSet<String>();

  // The world, so orders from any tile of a Settlement go to its seat (it
  //  buys and sells as one). Set by TileManager every week; not saved.
  private transient TileManager world;

  public void attach(TileManager tm)
  {
    world = tm;
  }

  // Where trade for tile 'c' is addressed: its settlement's seat
  private Coordinate seat(Coordinate c)
  {
    return world == null ? c : world.seatOf(c);
  }

  // Ask to buy 'qty' of 'r' for 'buyer' this week (adds to any order already
  //  posted). What's already on its way to the buyer is taken off.
  public void post(Coordinate buyer, Resource r, int qty)
  {
    if (!tradable(r) || qty <= 0) return;
    buyer = seat(buyer);
    int want = qty - inTransit(buyer, r);
    if (want <= 0) return;
    orders.computeIfAbsent(buyer, k -> new EnumMap<Resource, Integer>(Resource.class)).merge(r, want, Integer::sum);
  }

  // How much of 'r' is on its way to 'c'
  public int inTransit(Coordinate c, Resource r)
  {
    c = seat(c);
    int n = 0;
    for (Shipment s : in_transit)
    {
      if (s.to == c) n += s.goods.getOrDefault(r, 0);
    }
    return n;
  }

  public List<Shipment> getInTransit()
  {
    return in_transit;
  }

  // Orders 'c' posted last week (what it's trying to buy)
  public Map<Resource, Integer> getOrders(Coordinate c)
  {
    Map<Resource, Integer> m = last_orders.get(seat(c));
    return m == null ? Collections.<Resource, Integer>emptyMap() : m;
  }

  // Weeks in a row nobody in range could sell 'r' to 'c'
  public int getUnmetWeeks(Coordinate c, Resource r)
  {
    return unmet_weeks.getOrDefault(seat(c) + ">" + r, 0);
  }

  public Map<String, Map<Resource, Integer>> getYearSold()
  {
    return year_sold;
  }

  public Map<String, Map<Resource, Integer>> getYearPaid()
  {
    return year_paid;
  }

  // ---------------------------------------------------------------------
  // What a settlement keeps for itself
  // ---------------------------------------------------------------------

  // How much of 'r' the settlement at 'c' keeps: a year of upkeep, what its
  //  projects and trainees still need, and (food) FOOD_KEEP_WEEKS of eating
  public static int keep(TileManager tm, Coordinate c, Resource r)
  {
    Tile t = tm.getTile(c);
    // A settlement keeps enough for all its tiles
    Settlement g = t.getSettlement();
    List<Tile> tiles = g != null ? g.getTiles() : Collections.singletonList(t);
    int keep = 0;
    for (Tile each : tiles)
    {
      if (isFood(r))
      {
        keep += each.getPopulation().getBreadNeededPerWeek() * FOOD_KEEP_WEEKS;
      }
      keep += Infrastructure.upkeepPerYear(each.getInfrastructureLevel()).getOrDefault(r, 0);
      keep += each.getTrainingMaterialsNeeded().getOrDefault(r, 0);
      for (Project p : tm.getActiveProjects(each.getCoordinate()))
      {
        keep += Math.max(0, p.getKit().getOrDefault(r, 0) - p.getStore().getOrDefault(r, 0));
      }
    }
    // Something it's trying to buy, it won't sell
    Map<Resource, Integer> mine = tm.getTrade().getOrders(c);
    if (mine.containsKey(r)) keep += mine.get(r) + t.getResourceQuantity(r);
    return keep;
  }

  // What the settlement at 'c' could sell of 'r'
  public static int surplus(TileManager tm, Coordinate c, Resource r)
  {
    if (r == Resource.MEAT) return 0;  // spoils too fast to cart around
    return Math.max(0, tm.getTile(c).getResourceQuantity(r) - keep(tm, c, r));
  }

  // Whether some settlement within range of 'buyer' produces 'r' (has
  //  workers who harvest or make it) or holds a surplus of it
  public static boolean producedNearby(TileManager tm, Coordinate buyer, Resource r)
  {
    for (Coordinate s : tm.getSettlements())
    {
      if (s == buyer || s.distance(buyer) > TRADE_RANGE) continue;
      if (surplus(tm, s, r) > 0) return true;
      Occupation job = Project.harvesterFor(tm.getTile(s), r);
      if (job != null && tm.getTile(s).getAvailable(job) + tm.getTile(s).getInTraining(job, null) > 0) return true;
    }
    return false;
  }

  // ---------------------------------------------------------------------
  // A week of trade
  // ---------------------------------------------------------------------

  public void step(TileManager tm)
  {
    attach(tm);
    deliver(tm);
    // Forget sales older than HISTORY_WEEKS
    getHistory().removeIf(s -> Sim.getTick() - s.tick >= HISTORY_WEEKS);
    // Sellers in range of each buyer, nearest first: one per settlement
    //  (its seat), not counting the buyer's own
    for (Map.Entry<Coordinate, Map<Resource, Integer>> b : orders.entrySet())
    {
      Coordinate buyer = b.getKey();
      if (!tm.isSettlement(buyer)) continue;
      List<Coordinate> sellers = new ArrayList<Coordinate>();
      for (Settlement g : tm.getSettlementGroups())
      {
        Coordinate s = g.getSeat();
        if (s != buyer && s.distance(buyer) <= TRADE_RANGE) sellers.add(s);
      }
      sellers.sort((x, y) -> Double.compare(x.distance(buyer), y.distance(buyer)));
      for (Map.Entry<Resource, Integer> o : b.getValue().entrySet())
      {
        Resource r = o.getKey();
        int want = o.getValue();
        boolean any_seller = false;
        for (Coordinate s : sellers)
        {
          if (want <= 0) break;
          int can = surplus(tm, s, r);
          if (can <= 0) continue;
          any_seller = true;
          want -= sell(tm, s, buyer, r, Math.min(can, want));
        }
        String key = buyer + ">" + r;
        if (any_seller) unmet_weeks.remove(key);
        else unmet_weeks.merge(key, 1, Integer::sum);
      }
    }
    // Orders not posted this week are no longer unmet
    unmet_weeks.keySet().removeIf(k -> {
      for (Map.Entry<Coordinate, Map<Resource, Integer>> b : orders.entrySet())
        for (Resource r : b.getValue().keySet())
          if (k.equals(b.getKey() + ">" + r)) return false;
      return true;
    });
    last_orders = new LinkedHashMap<Coordinate, Map<Resource, Integer>>(orders);
    orders.clear();
  }

  // 'seller' sells up to 'qty' of 'r' to 'buyer', who pays what it can.
  //  Returns how many were sold.
  private int sell(TileManager tm, Coordinate seller, Coordinate buyer, Resource r, int qty)
  {
    Tile bt = tm.getTile(buyer);
    Tile st = tm.getTile(seller);
    double unit = VALUE.get(r);
    // What the buyer can pay with: food for goods, spare goods for food
    Map<Resource, Integer> payment = new EnumMap<Resource, Integer>(Resource.class);
    double owed = qty * unit;
    // Goods are paid with whatever the buyer has most of to spare (a
    //  quarry pays in stone), by value
    List<Resource> pay_with = new ArrayList<Resource>(Arrays.asList(isFood(r) ? GOODS_PAYMENT : FOOD_PAYMENT));
    if (isFood(r))
    {
      final Map<Resource, Double> spare_value = new EnumMap<Resource, Double>(Resource.class);
      for (Resource p : pay_with) spare_value.put(p, surplus(tm, buyer, p) * VALUE.get(p));
      pay_with.sort((x, y) -> Double.compare(spare_value.get(y), spare_value.get(x)));
    }
    for (Resource p : pay_with)
    {
      if (owed <= 1e-9) break;
      int spare;
      if (isFood(p))
      {
        int food_keep = bt.getPopulation().getBreadNeededPerWeek() * FOOD_SPEND_KEEP_WEEKS;
        spare = p == Resource.BREAD ? bt.getResourceQuantity(p) - food_keep : bt.getResourceQuantity(p);
      }
      else
      {
        spare = surplus(tm, buyer, p);
      }
      if (spare <= 0) continue;
      int n = Math.min(spare, (int)Math.ceil(owed / VALUE.get(p) - 1e-9));
      if (n <= 0) continue;
      payment.put(p, n);
      owed -= n * VALUE.get(p);
    }
    // Can't pay for all of it: buy as much as was paid for
    if (owed > 1e-9)
    {
      double paid = qty * unit - owed;
      qty = (int)Math.floor(paid / unit + 1e-9);
      if (qty <= 0) return 0;
      // Trim the payment to the smaller order
      double due = qty * unit;
      Map<Resource, Integer> trimmed = new EnumMap<Resource, Integer>(Resource.class);
      for (Map.Entry<Resource, Integer> p : payment.entrySet())
      {
        if (due <= 1e-9) break;
        int n = Math.min(p.getValue(), (int)Math.ceil(due / VALUE.get(p.getKey()) - 1e-9));
        trimmed.put(p.getKey(), n);
        due -= n * VALUE.get(p.getKey());
      }
      payment = trimmed;
    }
    // Goods leave the seller, payment leaves the buyer; both travel
    st.extractResource(r, qty);
    if (isFood(r)) st.addFoodSold(qty);
    for (Map.Entry<Resource, Integer> p : payment.entrySet()) bt.extractResource(p.getKey(), p.getValue());
    // Along the road between them; the payment goes back the same way
    Route way = route(tm, seller, buyer);
    long arrives = Sim.getTick() + way.weeks;
    List<Coordinate> back = new ArrayList<Coordinate>(way.path);
    Collections.reverse(back);
    Map<Resource, Integer> goods = new EnumMap<Resource, Integer>(Resource.class);
    goods.put(r, qty);
    in_transit.add(new Shipment(seller, buyer, goods, arrives, way.path, Sim.getTick()));
    in_transit.add(new Shipment(buyer, seller, payment, arrives, back, Sim.getTick()));
    if (way.by_land)
    {
      double paid_value = 0.0;
      for (Map.Entry<Resource, Integer> p : payment.entrySet()) paid_value += p.getValue() * VALUE.getOrDefault(p.getKey(), 0.0);
      wear(tm, way.path, qty * unit);
      wear(tm, way.path, paid_value);
    }
    String route = seller + ">" + buyer;
    year_sold.computeIfAbsent(route, k -> new EnumMap<Resource, Integer>(Resource.class)).merge(r, qty, Integer::sum);
    getHistory().add(new Sale(Sim.getTick(), seller, buyer, r, qty, new EnumMap<Resource, Integer>(payment)));
    for (Map.Entry<Resource, Integer> p : payment.entrySet())
    {
      year_paid.computeIfAbsent(route, k -> new EnumMap<Resource, Integer>(Resource.class)).merge(p.getKey(), p.getValue(), Integer::sum);
    }
    if (announced.add(route + ">" + r))
    {
      tm.logEvent(String.format("Trade: %s started selling %s to %s (first load: %d for %s, arriving in %d weeks)",
        seller, r, buyer, qty, payment, arrives - Sim.getTick()));
    }
    return qty;
  }

  // Hand over shipments that have arrived
  private void deliver(TileManager tm)
  {
    Iterator<Shipment> it = in_transit.iterator();
    while (it.hasNext())
    {
      Shipment s = it.next();
      if (s.arrives > Sim.getTick()) continue;
      Tile t = tm.getTile(s.to);
      for (Map.Entry<Resource, Integer> g : s.goods.entrySet()) t.addResource(g.getKey(), g.getValue());
      it.remove();
    }
  }

  // A line per trade route for the year, then start the next year's tally
  public List<String> drainYear()
  {
    List<String> out = new ArrayList<String>();
    for (Map.Entry<String, Map<Resource, Integer>> e : year_sold.entrySet())
    {
      String[] ends = e.getKey().split(">");
      out.add(String.format("Trade this year: %s sold %s to %s for %s", ends[0], e.getValue(), ends[1],
        year_paid.getOrDefault(e.getKey(), Collections.<Resource, Integer>emptyMap())));
    }
    year_sold.clear();
    year_paid.clear();
    return out;
  }
}
