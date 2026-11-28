import java.util.*;

// A Tile's market: who owns what, and what things cost.
//
// BREAD is the money. Every job group in a Tile (all its FARMERs, all its
// MILLERs, ...) owns what it makes and keeps a purse of BREAD. Each week, in
// between harvesting and crafting (see Tile.harvest_resources):
//  - groups offer what they don't need themselves
//  - groups, households and the village say what they want at today's
//    prices, as far as their spare BREAD stretches
//  - what can be traded is, at today's price; a share of each sale
//    (MARKET_TAX) goes to the village
//  - prices move: up when more was wanted than offered, down when less
//
// The village (the Tile's commons) owns everything no group does: what's
// gathered from the land, what arrives by trade or with newcomers, taxes.
// Its BREAD is the village purse. It sells what it holds beyond its upkeep
// reserve (Tile.keepForUpkeep) and buys what it's short of.
//
// Eating (feed): each group eats its own food. A group that can't feed
// itself is helped from the village stores, then by the other groups, so
// nobody starves while there's food in the Tile. How much help each group
// needed is recorded: those jobs don't pay.
//
// NOTE - Code that adds to a Tile directly (Tile.addResource) gives it to
//  the village. Code that takes from it directly takes the village's first,
//  then the groups' (see reconcile).
public class Market implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  // Share of every sale that goes to the village purse
  public static final double MARKET_TAX = 0.05;
  // How fast prices move: wanting twice what's offered raises a price ~10%
  //  in a week (exp(0.3 / 3)); nothing offered at all, ~35%
  public static final double PRICE_SPEED = 0.3;
  // Prices stay within these multiples of Trade.VALUE
  public static final double MIN_PRICE_FACTOR = 0.02;
  public static final double MAX_PRICE_FACTOR = 50.0;
  // Weeks of food a group keeps before spending BREAD on anything else
  public static final int FOOD_RESERVE_WEEKS = 2;
  // Share of the village purse it spends in a week
  public static final double VILLAGE_SPEND_PER_WEEK = 0.1;
  // Weighting of this week in the running averages (about a quarter year)
  public static final double AVERAGE_WEIGHT = 0.08;
  // Makers may buy their materials on credit, owing up to this many weeks
  //  of what they make. The debt is a negative BREAD purse, paid off as they
  //  earn; the village is the lender.
  public static final double CREDIT_WEEKS = 4.0;
  // Share of their food households like to have as MEAT
  public static final double MEAT_SHARE = 0.3;

  // How much buyers cut back as a price rises: wanted = base * (VALUE /
  //  price) ^ elasticity. 0 = buy the same whatever it costs; 1 = spend
  //  the same amount whatever it costs.
  public static final Map<Resource, Double> ELASTICITY = new EnumMap<Resource, Double>(Resource.class);
  static
  {
    ELASTICITY.put(Resource.WHEAT, 0.2);
    ELASTICITY.put(Resource.MEAT, 1.0);
    ELASTICITY.put(Resource.LOGS, 0.5);
    ELASTICITY.put(Resource.STONE, 0.5);
    ELASTICITY.put(Resource.BRICK, 0.5);
    ELASTICITY.put(Resource.LUMBER, 1.0);
    ELASTICITY.put(Resource.TOOLS, 1.0);
  }
  // However cheap something gets, buyers want at most this many times
  //  their usual amount
  public static final double MAX_CHEAP_BUYING = 2.0;
  // Sellers of goods that keep hold back when the price is low: below
  //  HOLD_BELOW of Trade.VALUE they sell nothing, above SELL_ALL_ABOVE all
  //  they can spare, and a share in between. Food that spoils fast (MEAT)
  //  is sold whatever it fetches, and so is WHEAT: farmers live on selling
  //  it, and holding it back would leave the millers short.
  public static final double HOLD_BELOW = 0.25;
  public static final double SELL_ALL_ABOVE = 0.75;
  public static final double PERISHABLE_PER_WEEK = 0.05;

  // Share of what they can spare that sellers offer at price 'p' for 'r'
  public static double sellingShare(Resource r, double p)
  {
    if (r == Resource.WHEAT || Food.SPOILAGE_PER_WEEK.getOrDefault(r, 0.0) >= PERISHABLE_PER_WEEK) return 1.0;
    double x = p / reference(r);
    return Math.max(0.0, Math.min(1.0, (x - HOLD_BELOW) / (SELL_ALL_ABOVE - HOLD_BELOW)));
  }
  // Elasticity of what the village buys for upkeep and building
  public static final double VILLAGE_ELASTICITY = 0.3;

  // What a household uses up in a year, per person, when it can afford it:
  //  lumber for repairs and furniture, tools that wear out
  public static final Map<Resource, Double> HOUSEHOLD_PER_YEAR = new EnumMap<Resource, Double>(Resource.class);
  static
  {
    HOUSEHOLD_PER_YEAR.put(Resource.LUMBER, 2.0);
    HOUSEHOLD_PER_YEAR.put(Resource.TOOLS, 0.1);
  }

  // What each job group owns
  private final EnumMap<Occupation, EnumMap<Resource, Double>> held =
    new EnumMap<Occupation, EnumMap<Resource, Double>>(Occupation.class);
  // Today's prices, in BREAD
  private final EnumMap<Resource, Double> price = new EnumMap<Resource, Double>(Resource.class);
  // Food has been handed out to the groups
  private boolean seeded = false;

  // Last week: offered, wanted (at the price it was sold for), and sold
  private final EnumMap<Resource, Double> offered = new EnumMap<Resource, Double>(Resource.class);
  private final EnumMap<Resource, Double> wanted = new EnumMap<Resource, Double>(Resource.class);
  private final EnumMap<Resource, Double> sold = new EnumMap<Resource, Double>(Resource.class);
  // This week, per group: BREAD earned, and food they were given
  private final EnumMap<Occupation, Double> earned = new EnumMap<Occupation, Double>(Occupation.class);
  private final EnumMap<Occupation, Double> helped = new EnumMap<Occupation, Double>(Occupation.class);
  // Running averages per worker per week: BREAD earned, food given
  private final EnumMap<Occupation, Double> income = new EnumMap<Occupation, Double>(Occupation.class);
  private final EnumMap<Occupation, Double> relief = new EnumMap<Occupation, Double>(Occupation.class);
  // Running average of the village's takings a week (taxes and sales)
  private double village_income = 0.0;
  private double village_earned = 0.0;
  // BREAD each group still has to spend this week, after the market
  private final EnumMap<Occupation, Double> spendable = new EnumMap<Occupation, Double>(Occupation.class);

  // ---------------------------------------------------------------------
  // Owning things
  // ---------------------------------------------------------------------

  public double held(Occupation o, Resource r)
  {
    EnumMap<Resource, Double> m = held.get(o);
    return m == null ? 0.0 : m.getOrDefault(r, 0.0);
  }

  public Map<Resource, Double> getHoldings(Occupation o)
  {
    EnumMap<Resource, Double> m = held.get(o);
    return m == null ? Collections.<Resource, Double>emptyMap() : Collections.unmodifiableMap(m);
  }

  public void credit(Occupation o, Resource r, double q)
  {
    if (o == null || q <= 0.0) return;
    held.computeIfAbsent(o, k -> new EnumMap<Resource, Double>(Resource.class)).merge(r, q, Double::sum);
  }

  // Take up to 'q' of 'r' from group 'o''s holdings; returns how much
  public double debit(Occupation o, Resource r, double q)
  {
    EnumMap<Resource, Double> m = held.get(o);
    if (m == null || q <= 0.0) return 0.0;
    double have = m.getOrDefault(r, 0.0);
    if (have <= 0.0) return 0.0;
    double take = Math.min(have, q);
    if (have - take <= 1e-9) m.remove(r);
    else m.put(r, have - take);
    return take;
  }

  // Group 'o' pays 'amount' of BREAD, going into debt if it must
  public void pay(Occupation o, double amount)
  {
    if (o == null || amount <= 0.0) return;
    held.computeIfAbsent(o, k -> new EnumMap<Resource, Double>(Resource.class)).merge(Resource.BREAD, -amount, Double::sum);
  }

  // BREAD group 'o' owes
  public double debt(Occupation o)
  {
    return Math.max(0.0, -held(o, Resource.BREAD));
  }

  // BREAD more that group 'o' may borrow to buy materials for 'recipe',
  //  'workers' of them at infrastructure 'level' (see CREDIT_WEEKS)
  public double creditRoom(Occupation o, Recipe recipe, double workers, int level)
  {
    double week = workers * recipe.ratePerTick(level) * price(recipe.product);
    return Math.max(0.0, week * CREDIT_WEEKS - debt(o));
  }

  // All the groups' holdings of 'r' (debts don't count)
  public double totalHeld(Resource r)
  {
    double n = 0.0;
    for (EnumMap<Resource, Double> m : held.values()) n += Math.max(0.0, m.getOrDefault(r, 0.0));
    return n;
  }

  // What the village owns of 'r' at 't': whatever no group does
  public double commons(MarketPlace t, Resource r)
  {
    return Math.max(0.0, t.getResourceQuantity(r) - totalHeld(r));
  }

  // What the village could sell of 'r' (it keeps its upkeep reserve, and
  //  its food for anyone who goes hungry)
  public double villageSpare(MarketPlace t, Resource r)
  {
    if (!Trade.tradable(r) || Food.isFood(r)) return 0.0;
    return Math.max(0.0, commons(t, r) - t.keepForUpkeep(r));
  }

  // Groups can't own more than is there. Something took from the Tile
  //  directly (building, upkeep, trade, people moving out) and the village
  //  didn't have it all: the groups lose the rest in proportion. Goods
  //  (not food) taken that way are paid for from the village purse, as far
  //  as it goes.
  public void reconcile(MarketPlace t)
  {
    for (Resource r : Resource.values())
    {
      double total = totalHeld(r);
      if (total <= 0.0) continue;
      double stock = t.getResourceQuantity(r);
      if (total <= stock + 1e-6) continue;
      double keep = stock / total;
      for (Map.Entry<Occupation, EnumMap<Resource, Double>> g : held.entrySet())
      {
        double had = g.getValue().getOrDefault(r, 0.0);
        if (had <= 0.0) continue;
        g.getValue().put(r, had * keep);
        if (!Food.isFood(r) && r != Resource.WHEAT && Trade.tradable(r))
        {
          double owed = had * (1.0 - keep) * price(r);
          double pay = Math.min(owed, commons(t, Resource.BREAD));
          if (pay > 0.0) credit(g.getKey(), Resource.BREAD, pay);
        }
      }
    }
  }

  // Everyone's share of 'r' shrinks by the same factor (spoilage)
  public void scale(Resource r, double factor)
  {
    for (EnumMap<Resource, Double> m : held.values())
    {
      Double v = m.get(r);
      if (v != null && v > 0.0) m.put(r, v * factor);
    }
  }

  // ---------------------------------------------------------------------
  // Prices
  // ---------------------------------------------------------------------

  // What 'r' sells for here, in BREAD
  public double price(Resource r)
  {
    if (r == Resource.BREAD) return 1.0;
    Double p = price.get(r);
    return p != null ? p : reference(r);
  }

  // Where prices start: Trade.VALUE
  public static double reference(Resource r)
  {
    return Trade.VALUE.getOrDefault(r, 1.0);
  }

  public Map<Resource, Double> getPrices() { return Collections.unmodifiableMap(price); }
  public Map<Resource, Double> getOffered() { return Collections.unmodifiableMap(offered); }
  public Map<Resource, Double> getWanted() { return Collections.unmodifiableMap(wanted); }
  public Map<Resource, Double> getSold() { return Collections.unmodifiableMap(sold); }
  // BREAD a week one worker of 'o' earns, on average lately
  public double getIncome(Occupation o) { return income.getOrDefault(o, 0.0); }
  // Food a week one worker of 'o' (and family) was given, on average lately
  public double getRelief(Occupation o) { return relief.getOrDefault(o, 0.0); }
  public double getVillageIncome() { return village_income; }

  // Share of what food sells for that its materials may cost at most: the
  //  rest is the makers' (a miller keeps about a tenth of the bread)
  public static final double FOOD_INPUT_SHARE = 0.9;

  // Most 'r' can cost if it goes into a food recipe: FOOD_INPUT_SHARE of
  //  what its share of the food sells for (no cap otherwise)
  public double foodInputCap(Resource r)
  {
    double cap = Double.MAX_VALUE;
    for (Recipe recipe : Recipe.ALL)
    {
      if (!Food.isFood(recipe.product) || !recipe.inputs.containsKey(r)) continue;
      double worth = price(recipe.product);
      for (Map.Entry<Resource, Double> in : recipe.inputs.entrySet())
      {
        if (in.getKey() != r) worth -= in.getValue() * price(in.getKey());
      }
      cap = Math.min(cap, FOOD_INPUT_SHARE * worth / recipe.inputs.get(r));
    }
    return cap;
  }

  // What one 'recipe' product is worth here over what goes into it
  public double margin(Recipe recipe)
  {
    double v = price(recipe.product);
    for (Map.Entry<Resource, Double> in : recipe.inputs.entrySet()) v -= in.getValue() * price(in.getKey());
    return v;
  }

  // What makers of 'o' at 't' make when nothing's ordered: whichever of
  //  their recipes earns most in a week at today's prices, leaving out
  //  products the village already has plenty of (Tile.DEFAULT_STOCK; food
  //  excepted). Null if none of them pays.
  public Recipe bestRecipe(MarketPlace t, Occupation o)
  {
    Recipe best = null;
    double best_week = 0.0;
    for (Recipe recipe : Recipe.byMaker(o))
    {
      if (!Food.isFood(recipe.product) && t.unreserved(recipe.product) >= Tile.DEFAULT_STOCK) continue;
      // Its materials have to be here
      boolean here = true;
      for (Resource in : recipe.inputs.keySet()) if (t.getResourceQuantity(in) <= 0) here = false;
      if (!here) continue;
      // Food is always made: it feeds people, and BREAD is the money
      double week = Food.isFood(recipe.product) ? Double.MAX_VALUE / 2
                  : margin(recipe) * recipe.ratePerTick(0);
      if (week > best_week)
      {
        best = recipe;
        best_week = week;
      }
    }
    return best;
  }

  // ---------------------------------------------------------------------
  // The weekly market
  // ---------------------------------------------------------------------

  // People in each group, children shared out among the groups by their
  //  number of adults
  public static Map<Occupation, Double> members(Population pop)
  {
    Map<Occupation, Double> m = new EnumMap<Occupation, Double>(Occupation.class);
    int adults = 0;
    for (Occupation o : Occupation.values())
    {
      int n = pop.queryNumOfOccupation(o);
      if (n > 0)
      {
        m.put(o, (double)n);
        adults += n;
      }
    }
    if (adults == 0) return m;
    double per_adult = (double)pop.getPopulation() / adults;
    for (Map.Entry<Occupation, Double> e : m.entrySet()) e.setValue(e.getValue() * per_adult);
    return m;
  }

  // First market at this Tile: the food in store is shared out among the
  //  groups so they can buy and sell
  private void seed(MarketPlace t, Map<Occupation, Double> members)
  {
    seeded = true;
    double people = 0.0;
    for (double n : members.values()) people += n;
    if (people <= 0.0) return;
    for (Resource r : Food.FOODS)
    {
      double have = commons(t, r);
      for (Map.Entry<Occupation, Double> m : members.entrySet()) credit(m.getKey(), r, have * m.getValue() / people);
    }
  }

  // One buyer's wish for a good this week
  private static class Bid
  {
    final Occupation who;  // null = the village
    final double qty;
    final boolean used_up; // households: bought to use up
    final double credit;   // makers: BREAD they may borrow for it
    Bid(Occupation who, double qty, boolean used_up) { this(who, qty, used_up, 0.0); }
    Bid(Occupation who, double qty, boolean used_up, double credit)
    {
      this.who = who; this.qty = qty; this.used_up = used_up; this.credit = credit;
    }
  }

  // A week of trading at 't'. 'workers' is how many of each job are at
  //  work this week, counted as workers at infrastructure 0 (a worker on
  //  a tile at level I counts productionFactor(I) times; laborers helping
  //  count too, see Tile.atWork).
  public void trade(MarketPlace t, Map<Occupation, Double> workers)
  {
    reconcile(t);
    Map<Occupation, Double> members = t.members();
    if (members.isEmpty()) return;
    if (!seeded) seed(t, members);
    offered.clear();
    wanted.clear();
    sold.clear();

    // BREAD each group can spend: what it holds beyond FOOD_RESERVE_WEEKS
    //  of eating (MEAT counts towards that)
    Map<Occupation, Double> budget = new EnumMap<Occupation, Double>(Occupation.class);
    Map<Occupation, Double> need = new EnumMap<Occupation, Double>(Occupation.class);
    for (Map.Entry<Occupation, Double> m : members.entrySet())
    {
      Occupation o = m.getKey();
      double eat = m.getValue() * Population.BREAD_PER_WEEK;
      need.put(o, eat);
      double food = held(o, Resource.BREAD) + held(o, Resource.MEAT);
      budget.put(o, Math.max(0.0, Math.min(held(o, Resource.BREAD), food - eat * FOOD_RESERVE_WEEKS)));
    }
    double village_budget = commons(t, Resource.BREAD) * VILLAGE_SPEND_PER_WEEK;

    // What each maker's usual recipe uses this week
    Map<Occupation, Recipe> usual = new EnumMap<Occupation, Recipe>(Occupation.class);
    for (Occupation o : workers.keySet())
    {
      Recipe r = bestRecipe(t, o);
      if (r != null) usual.put(o, r);
    }

    // Food first, then the makers' materials, then everything else
    List<Resource> goods = new ArrayList<Resource>();
    goods.add(Resource.MEAT);
    goods.add(Resource.WHEAT);
    for (Resource r : Resource.values())
    {
      if (!goods.contains(r) && r != Resource.BREAD && Trade.tradable(r)) goods.add(r);
    }

    for (Resource r : goods)
    {
      double p = price(r);
      double ref = reference(r);
      double elasticity = ELASTICITY.getOrDefault(r, 1.0);
      // Cheap goods are bought more, but only up to MAX_CHEAP_BUYING times
      //  as much; makers stock up only on materials that keep
      double price_factor = Math.min(MAX_CHEAP_BUYING, Math.pow(ref / p, elasticity));

      // Offers: what groups don't need themselves, and the village's spare
      double selling = sellingShare(r, p);
      Map<Occupation, Double> offers = new EnumMap<Occupation, Double>(Occupation.class);
      double supply = 0.0;
      for (Map.Entry<Occupation, EnumMap<Resource, Double>> g : held.entrySet())
      {
        Occupation o = g.getKey();
        double have = g.getValue().getOrDefault(r, 0.0);
        if (have <= 0.0) continue;
        double keep = 0.0;
        if (r == Resource.MEAT) keep = need.getOrDefault(o, 0.0);
        Recipe u = usual.get(o);
        if (u != null && u.inputs.containsKey(r))
        {
          keep += workers.get(o) * u.ratePerTick(0) * u.inputs.get(r);
        }
        double offer = Math.max(0.0, have - keep) * selling;
        if (offer > 0.0)
        {
          offers.put(o, offer);
          supply += offer;
        }
      }
      double village_offer = villageSpare(t, r) * selling;
      supply += village_offer;

      // Bids, at today's price
      List<Bid> bids = new ArrayList<Bid>();
      if (r == Resource.MEAT)
      {
        for (Map.Entry<Occupation, Double> n : need.entrySet())
        {
          if (n.getKey() == Occupation.HUNTER) continue;
          double want = n.getValue() * MEAT_SHARE * price_factor - held(n.getKey(), r);
          if (want > 0.0) bids.add(new Bid(n.getKey(), want, false));
        }
      }
      // Makers' materials for a week's work, if their product sells for
      //  more than it costs to make, and isn't piling up
      for (Map.Entry<Occupation, Recipe> u : usual.entrySet())
      {
        Recipe recipe = u.getValue();
        if (!recipe.inputs.containsKey(r)) continue;
        // No more than it's worth to them: what the product sells for, less
        //  the other materials
        double worth = price(recipe.product);
        for (Map.Entry<Resource, Double> in : recipe.inputs.entrySet())
        {
          if (in.getKey() != r) worth -= in.getValue() * price(in.getKey());
        }
        if (p > worth / recipe.inputs.get(r)) continue;
        double use = workers.get(u.getKey()) * recipe.ratePerTick(0) * recipe.inputs.get(r);
        boolean keeps = Food.SPOILAGE_PER_WEEK.getOrDefault(r, 0.0) < PERISHABLE_PER_WEEK;
        double want = use * (keeps ? price_factor : Math.min(1.0, price_factor)) - held(u.getKey(), r);
        double room = creditRoom(u.getKey(), recipe, workers.get(u.getKey()), 0);
        if (want > 0.0) bids.add(new Bid(u.getKey(), want, false, room));
      }
      // Households, if they have the BREAD to spare
      Double per_year = HOUSEHOLD_PER_YEAR.get(r);
      if (per_year != null)
      {
        for (Map.Entry<Occupation, Double> m : members.entrySet())
        {
          double want = m.getValue() * Sim.perTick(per_year) * price_factor;
          if (want > 0.0) bids.add(new Bid(m.getKey(), want, true));
        }
      }
      // The village, for upkeep and its next level
      double village_short = Math.max(0.0, t.keepForUpkeep(r) - commons(t, r));
      if (village_short > 0.0)
      {
        bids.add(new Bid(null, village_short * Math.min(1.0, Math.pow(ref / p, VILLAGE_ELASTICITY)), false));
      }

      // Nobody buys more than they can pay for
      double demand = 0.0;
      double[] qty = new double[bids.size()];
      for (int i = 0; i < bids.size(); i++)
      {
        Bid b = bids.get(i);
        double money = b.who == null ? village_budget : budget.getOrDefault(b.who, 0.0) + b.credit;
        qty[i] = Math.max(0.0, Math.min(b.qty, money / p));
        demand += qty[i];
      }

      offered.put(r, supply);
      wanted.put(r, demand);
      double traded = Math.min(supply, demand);
      if (traded > 1e-9)
      {
        sold.put(r, traded);
        // Buyers get their share of what's sold, and pay for it
        double used_up = 0.0;
        for (int i = 0; i < bids.size(); i++)
        {
          if (qty[i] <= 0.0) continue;
          Bid b = bids.get(i);
          double got = traded * qty[i] / demand;
          double cost = got * p;
          if (b.who == null)
          {
            // The village's BREAD and goods are what no group holds, so
            //  paying and receiving happen as the sellers are paid below
            village_budget -= cost;
          }
          else
          {
            pay(b.who, cost);
            budget.put(b.who, Math.max(0.0, budget.get(b.who) - cost));
            // Materials are a cost of the work; households' buys aren't
            if (!b.used_up) earned.merge(b.who, -cost, Double::sum);
            if (b.used_up) used_up += got;
            else credit(b.who, r, got);
          }
        }
        // Sellers hand it over and are paid, less the village's cut
        double from_groups = 0.0;
        for (Map.Entry<Occupation, Double> s : offers.entrySet())
        {
          double gave = traded * s.getValue() / supply;
          debit(s.getKey(), r, gave);
          from_groups += gave;
          double pay = gave * p * (1.0 - MARKET_TAX);
          credit(s.getKey(), Resource.BREAD, pay);
          earned.merge(s.getKey(), pay, Double::sum);
        }
        village_earned += traded * p * MARKET_TAX + (traded - from_groups) * p;
        // Bought to use up (worn out, burnt, built into homes)
        if (used_up > 0.0) t.extractResource(r, Sim.roundStochastic(used_up));
      }

      // The price moves towards where what's wanted meets what's offered
      if (supply + demand > 1e-9)
      {
        double excess = (demand - supply) / (demand + supply);
        double next = p * Math.exp(PRICE_SPEED * excess);
        // Never so dear that making food from it stops paying (millers must
        //  always buy WHEAT: a week without milling can starve a village)
        next = Math.min(next, foodInputCap(r));
        price.put(r, Math.max(ref * MIN_PRICE_FACTOR, Math.min(ref * MAX_PRICE_FACTOR, next)));
      }
    }
    spendable.clear();
    spendable.putAll(budget);
  }

  // BREAD group 'o' has left to spend this week
  public double spendable(Occupation o)
  {
    return Math.max(0.0, spendable.getOrDefault(o, 0.0));
  }

  // A maker of 'o' used 'used' of village-owned 'r' as a material: it pays
  //  the village today's price, on credit if need be
  public void payVillage(Occupation o, Resource r, double used)
  {
    double cost = used * price(r);
    pay(o, cost);
    spendable.put(o, Math.max(0.0, spendable(o) - cost));
    earned.merge(o, -cost, Double::sum);
    village_earned += cost;
  }

  // Group 'o' made 'q' BREAD (it's money: that's income straight away)
  public void baked(Occupation o, double q)
  {
    if (o != null && q > 0.0) earned.merge(o, q, Double::sum);
  }

  // The village pays group 'o' for work it ordered (production orders):
  //  the value the work added, as far as the purse goes
  public void payForWork(MarketPlace t, Occupation o, double value)
  {
    double pay = Math.min(value, commons(t, Resource.BREAD));
    if (pay <= 0.0) return;
    credit(o, Resource.BREAD, pay);
    earned.merge(o, pay, Double::sum);
  }

  // ---------------------------------------------------------------------
  // Eating
  // ---------------------------------------------------------------------

  // Feed 't''s people 'needed' food this week: each group from its own
  //  stores (MEAT first), then the hungry from the village's, then from
  //  the other groups'. Returns how much was eaten.
  public int feed(MarketPlace t, int needed)
  {
    reconcile(t);
    Map<Occupation, Double> members = t.members();
    double people = 0.0;
    for (double n : members.values()) people += n;
    int eaten = 0;
    Map<Occupation, Double> short_of = new EnumMap<Occupation, Double>(Occupation.class);
    double hungry = 0.0;
    for (Map.Entry<Occupation, Double> m : members.entrySet())
    {
      Occupation o = m.getKey();
      double want = people > 0.0 ? needed * m.getValue() / people : 0.0;
      for (Resource r : Food.FOODS)
      {
        int take = (int)Math.floor(Math.min(want, held(o, r)));
        if (take <= 0) continue;
        take = t.extractResource(r, take);
        debit(o, r, take);
        want -= take;
        eaten += take;
      }
      if (want > 0.0)
      {
        short_of.put(o, want);
        hungry += want;
      }
    }
    // The rest: from groups with food beyond FOOD_RESERVE_WEEKS (in
    //  proportion to what they have spare), then the village's, then
    //  everyone's. The village keeps its purse for upkeep while it can.
    int rest = needed - eaten;
    if (rest > 0)
    {
      int given = 0;
      Map<Occupation, Double> spare = new EnumMap<Occupation, Double>(Occupation.class);
      double all_spare = 0.0;
      for (Map.Entry<Occupation, Double> m : members.entrySet())
      {
        double food = Math.max(0.0, held(m.getKey(), Resource.MEAT)) + Math.max(0.0, held(m.getKey(), Resource.BREAD));
        double s = food - m.getValue() * Population.BREAD_PER_WEEK * FOOD_RESERVE_WEEKS;
        if (s > 0.0)
        {
          spare.put(m.getKey(), s);
          all_spare += s;
        }
      }
      if (all_spare > 0.0)
      {
        double share = Math.min(1.0, rest / all_spare);
        for (Map.Entry<Occupation, Double> s : spare.entrySet())
        {
          double give = s.getValue() * share;
          for (Resource r : Food.FOODS)
          {
            int take = (int)Math.floor(Math.min(give, Math.max(0.0, held(s.getKey(), r))));
            if (take <= 0 || given >= rest) continue;
            take = Math.min(take, rest - given);
            take = t.extractResource(r, take);
            debit(s.getKey(), r, take);
            given += take;
            give -= take;
          }
        }
      }
      for (Resource r : Food.FOODS)
      {
        int take = Math.min(rest - given, (int)Math.floor(commons(t, r)));
        if (take > 0) given += t.extractResource(r, take);
      }
      for (Resource r : Food.FOODS)
      {
        if (given >= rest) break;
        int take = t.extractResource(r, rest - given);
        given += take;
        // Taken from the groups that still had some
        double total = totalHeld(r);
        if (total > 0.0) scale(r, Math.max(0.0, (total - take) / total));
      }
      eaten += given;
      if (hungry > 0.0)
      {
        for (Map.Entry<Occupation, Double> s : short_of.entrySet())
        {
          helped.merge(s.getKey(), given * s.getValue() / hungry, Double::sum);
        }
      }
    }
    return eaten;
  }

  // End of the week: update the running averages per worker
  public void endWeek(MarketPlace place)
  {
    for (Occupation o : Occupation.values())
    {
      int n = place.countOf(o);
      if (n <= 0)
      {
        income.remove(o);
        relief.remove(o);
        held.remove(o);
        continue;
      }
      income.put(o, (1.0 - AVERAGE_WEIGHT) * income.getOrDefault(o, 0.0) + AVERAGE_WEIGHT * earned.getOrDefault(o, 0.0) / n);
      relief.put(o, (1.0 - AVERAGE_WEIGHT) * relief.getOrDefault(o, 0.0) + AVERAGE_WEIGHT * helped.getOrDefault(o, 0.0) / n);
    }
    village_income = (1.0 - AVERAGE_WEIGHT) * village_income + AVERAGE_WEIGHT * village_earned;
    earned.clear();
    helped.clear();
    village_earned = 0.0;
  }

  // Another settlement's market joins this one (they grew together): its
  //  groups' holdings and debts are added to this one's; prices stay
  public void absorb(Market other)
  {
    if (other == null || other == this) return;
    for (Map.Entry<Occupation, EnumMap<Resource, Double>> g : other.held.entrySet())
    {
      EnumMap<Resource, Double> mine = held.computeIfAbsent(g.getKey(), k -> new EnumMap<Resource, Double>(Resource.class));
      for (Map.Entry<Resource, Double> e : g.getValue().entrySet()) mine.merge(e.getKey(), e.getValue(), Double::sum);
    }
    seeded = seeded || other.seeded;
  }

  // A part of this settlement breaks away with 'share' of its people: it
  //  takes that share of every group's holdings (and debts) to 'other'
  public void splitInto(Market other, double share)
  {
    for (Map.Entry<Occupation, EnumMap<Resource, Double>> g : held.entrySet())
    {
      EnumMap<Resource, Double> theirs = other.held.computeIfAbsent(g.getKey(), k -> new EnumMap<Resource, Double>(Resource.class));
      for (Map.Entry<Resource, Double> e : g.getValue().entrySet())
      {
        theirs.merge(e.getKey(), e.getValue() * share, Double::sum);
        e.setValue(e.getValue() * (1.0 - share));
      }
    }
    other.price.putAll(price);
    other.seeded = true;
  }
}
