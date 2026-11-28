import java.util.*;

// A settlement: settled tiles that touch side to side, run as one place.
//
// Each Tile keeps its own land (terrain, fields, natural resources, game),
// infrastructure level, upkeep, population cap and residents. The
// settlement shares:
//  - one stockpile ('store'): every tile in it uses the same map, so what
//    a farm tile grows is there for the town's millers and its builders
//  - one market (Market): one set of prices and job groups, run once a week
//    for all its tiles
//  - one food plan: tiles only retrain for food when the settlement as a
//    whole is short (see TileManager.planSettlementFood)
//  - meals: everyone eats from the shared stores
//
// Settlements are found by TileManager.regroup(): settled tiles that touch
// on a side are one settlement. A tile settled next to one joins it; two
// that grow into each other merge (the bigger keeps its name); one cut in
// two splits, the part away from its seat getting a new name and a share of
// the stores.
public class Settlement implements java.io.Serializable, MarketPlace
{
  private static final long serialVersionUID = 1L;

  private final int id;
  private String name;
  // Where it started, or its most built-up tile: trade orders are addressed
  //  here, and it's marked on the map
  private Coordinate seat;
  private final List<Tile> tiles = new ArrayList<Tile>();
  // The shared stockpile, which every tile in it uses as its own
  private Map<Resource, Integer> store;
  private Market market = new Market();
  private final long founded;
  // The State it's part of (see TileManager.assignStates), or null
  private State state;

  public Settlement(int id, Coordinate seat, Map<Resource, Integer> store)
  {
    this.id = id;
    this.name = nameFor(id);
    this.seat = seat;
    this.store = store;
    this.founded = Sim.getTick();
  }

  public int getId() { return id; }
  public String getName() { return name; }
  public Coordinate getSeat() { return seat; }
  public void setSeat(Coordinate c) { seat = c; }
  public List<Tile> getTiles() { return tiles; }
  public Map<Resource, Integer> getStore() { return store; }
  public Market getMarket() { return market; }
  public void setMarket(Market m) { market = m; }
  public long getFounded() { return founded; }
  public State getState() { return state; }
  public void setState(State s) { state = s; }

  public String toString()
  {
    return name + " " + seat;
  }

  public int getPopulation()
  {
    int n = 0;
    for (Tile t : tiles) n += t.getPopulation().getPopulation();
    return n;
  }

  public int getChildCount()
  {
    int n = 0;
    for (Tile t : tiles) n += t.getPopulation().getChildCount();
    return n;
  }

  public int getBreadNeededPerWeek()
  {
    int n = 0;
    for (Tile t : tiles) n += t.getPopulation().getBreadNeededPerWeek();
    return n;
  }

  // Everyone it can hold (the tiles' population caps added up)
  public int getPopulationCap()
  {
    int n = 0;
    for (Tile t : tiles) n += Infrastructure.popCap(t.getInfrastructureLevel());
    return n;
  }

  public int getHighestLevel()
  {
    int best = 0;
    for (Tile t : tiles) best = Math.max(best, t.getInfrastructureLevel());
    return best;
  }

  public boolean contains(Coordinate c)
  {
    for (Tile t : tiles) if (t.getCoordinate() == c) return true;
    return false;
  }

  // ---------------------------------------------------------------------
  // MarketPlace
  // ---------------------------------------------------------------------

  public int getResourceQuantity(Resource r)
  {
    Integer q = store.get(r);
    return q == null ? 0 : q;
  }

  public int extractResource(Resource r, int quantity)
  {
    int have = getResourceQuantity(r);
    if (have <= 0 || quantity <= 0)
    {
      if (have <= 0) store.remove(r);
      return 0;
    }
    int take = Math.min(have, quantity);
    if (take == have) store.remove(r);
    else store.put(r, have - take);
    return take;
  }

  public void addResource(Resource r, int quantity)
  {
    if (quantity > 0) store.merge(r, quantity, Integer::sum);
  }

  // Two years of every tile's upkeep, plus the materials for the dearest
  //  next level among its tiles (one building project at a time)
  public int keepForUpkeep(Resource r)
  {
    int keep = 0;
    int next = 0;
    for (Tile t : tiles)
    {
      keep += Infrastructure.upkeepPerYear(t.getInfrastructureLevel()).getOrDefault(r, 0) * Tile.UPKEEP_RESERVE_YEARS;
      next = Math.max(next, Infrastructure.materials(t.getInfrastructureLevel() + 1).getOrDefault(r, 0));
    }
    return keep + next;
  }

  public int unreserved(Resource r)
  {
    return Math.max(0, getResourceQuantity(r) - keepForUpkeep(r));
  }

  public Map<Occupation, Double> members()
  {
    Map<Occupation, Double> m = new EnumMap<Occupation, Double>(Occupation.class);
    for (Tile t : tiles)
    {
      for (Map.Entry<Occupation, Double> e : Market.members(t.getPopulation()).entrySet())
      {
        m.merge(e.getKey(), e.getValue(), Double::sum);
      }
    }
    return m;
  }

  public int countOf(Occupation o)
  {
    int n = 0;
    for (Tile t : tiles) n += t.getPopulation().queryNumOfOccupation(o);
    return n;
  }

  // ---------------------------------------------------------------------
  // Names
  // ---------------------------------------------------------------------

  private static final String[] FRONT = {
    "Ald", "Bram", "Cor", "Dun", "Eld", "Fen", "Gal", "Hal", "Ist", "Kel", "Lor", "Mar",
    "Nor", "Os", "Pell", "Quar", "Ros", "Sel", "Tor", "Ul", "Vel", "Wyn", "Yar", "Zen" };
  private static final String[] BACK = {
    "mere", "ford", "holt", "wick", "stead", "brook", "vale", "ton", "haven", "moor",
    "crest", "field", "gate", "hollow", "bury", "watch", "mouth", "reach" };

  // A name that's the same for the same id every run (no random numbers
  //  are drawn, so naming doesn't change how a run unfolds)
  public static String nameFor(int id)
  {
    int f = (id * 7) % FRONT.length;
    int b = (id * 11 + id / FRONT.length) % BACK.length;
    String n = FRONT[f] + BACK[b];
    int round = id / (FRONT.length * BACK.length);
    return round > 0 ? n + " " + (round + 1) : n;
  }
}
