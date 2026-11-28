import java.util.*;

public class Population implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  // Rather than having a massive list of creatures, have a
  //  given creature profile and a number indicating how many
  //  of said profile there are. Manage numbers rather than
  //  a bunch of instances
  private Map<Creature, Integer> creatures;

  // Overrides random behavior. Intended for unit testing/
  // more deterministic behavior.
  private Boolean randomness_override = false;

  // How likely a given creature profile is to have some of its members
  //  change Occupation over a YEAR, and what fraction of them change.
  // NOTE : The value is represented as 1 / X
  public static final int EVOLVE_RATE = 100;

  // FOOD RULES
  // BREAD is the only food. Each creature eats one BREAD a day.
  public static final int BREAD_PER_DAY = 1;
  public static final int BREAD_PER_WEEK = BREAD_PER_DAY * Sim.DAYS_PER_WEEK;

  // Ages and sexes of everyone, children included. Adults here are the same
  //  people as in 'creatures' (kept in step by the methods below).
  private Demographics demographics = new Demographics();

  // Occupations children take up straight away when they come of age;
  //  anything else needs an apprenticeship (training)
  public static final Set<Occupation> UNSKILLED = Collections.unmodifiableSet(
    EnumSet.of(Occupation.LABORER, Occupation.PEASANT, Occupation.HIRELING));
  // Young adults waiting to start an apprenticeship in their parent's
  //  Occupation (they work as LABORERs meanwhile). Drained by the Tile.
  private Map<Occupation, Integer> apprentices = new EnumMap<Occupation, Integer>(Occupation.class);

  public Population()
  {
    this.creatures = new LinkedHashMap<Creature, Integer>();
  }

  public Demographics getDemographics()
  {
    return demographics;
  }

  // Number of adults (the people in the occupation profiles)
  public int getAdultCount()
  {
    int n = 0;
    for (int v : creatures.values()) n += v;
    return n;
  }

  public int getChildCount()
  {
    return demographics.childCount();
  }

  // Take the young adults waiting to start apprenticeships
  public Map<Occupation, Integer> drainApprentices()
  {
    Map<Occupation, Integer> out = apprentices;
    apprentices = new EnumMap<Occupation, Integer>(Occupation.class);
    return out;
  }

  // BREAD this population needs to eat in one tick (week). Children eat a
  //  full ration too.
  public int getBreadNeededPerWeek()
  {
    return getPopulation() * BREAD_PER_WEEK;
  }

  // Apply a week of eating when only 'bread_eaten' BREAD was available, and
  //  return how many starved to death.
  // A creature can go one week without BREAD; going the whole week without
  //  any kills it. BREAD is handed out a full week's ration (7) at a time so
  //  as many as possible eat; anyone left over got nothing all week and
  //  dies. Someone who gets part of a ration (1-6 BREAD) survives.
  // The dead are taken evenly from everyone, children included.
  public int starve(int bread_eaten)
  {
    int people = getPopulation();
    int fed = (Math.max(0, bread_eaten) + BREAD_PER_WEEK - 1) / BREAD_PER_WEEK;
    int dead = Math.max(0, people - fed);
    return removeProportionally(dead);
  }

  // Remove 'n' people spread evenly over everyone, adults and children.
  //  Returns how many were removed.
  public int removeProportionally(int n)
  {
    int total = getPopulation();
    if (n <= 0 || total == 0)
    {
      return 0;
    }
    if (n >= total)
    {
      wipeOutPopulation();
      return total;
    }
    int adults = getAdultCount();
    int adult_n = Math.min(adults, (int)Math.round((double)n * adults / total));
    int child_n = Math.min(getChildCount(), n - adult_n);
    adult_n = n - child_n;
    removeProfilesProportionally(adult_n);
    demographics.removeAdults(adult_n);
    demographics.removeChildren(child_n);
    return n;
  }

  // Remove 'n' adults from the occupation profiles in proportion to their
  //  size (largest remainder first, ties in map order), without touching
  //  the Demographics. Returns how many were removed.
  private int removeProfilesProportionally(int n)
  {
    int total = getAdultCount();
    if (n <= 0 || total == 0)
    {
      return 0;
    }
    if (n >= total)
    {
      wipeOutPopulation();
      return total;
    }
    ArrayList<Map.Entry<Creature, Integer>> entries = new ArrayList<Map.Entry<Creature, Integer>>(creatures.entrySet());
    int[] remove = new int[entries.size()];
    double[] remainder = new double[entries.size()];
    int assigned = 0;
    for (int i = 0; i < entries.size(); i++)
    {
      double exact = entries.get(i).getValue() * (double)n / total;
      remove[i] = (int)Math.floor(exact);
      remainder[i] = exact - remove[i];
      assigned += remove[i];
    }
    while (assigned < n)
    {
      int best = -1;
      for (int i = 0; i < entries.size(); i++)
      {
        if (remove[i] < entries.get(i).getValue() && (best < 0 || remainder[i] > remainder[best]))
        {
          best = i;
        }
      }
      remove[best]++;
      remainder[best] = -1.0;
      assigned++;
    }
    for (int i = 0; i < entries.size(); i++)
    {
      if (remove[i] > 0)
      {
        pullProfile(entries.get(i).getKey(), remove[i]);
      }
    }
    return n;
  }

  // Each person (adult or child) dies with chance 'p'. Returns the dead.
  public int killEach(double p)
  {
    int[] dead = demographics.killEach(p);
    removeProfilesProportionally(dead[0]);
    return dead[0] + dead[1];
  }

  // Move up to 'n' adults of Occupation 'o' to 'to', ages and all.
  //  Returns how many moved.
  public int transferOccupation(Population to, Occupation o, int n)
  {
    int moved = 0;
    for (Creature c : new ArrayList<Creature>(creatures.keySet()))
    {
      if (moved >= n) break;
      if (c.getOccupation() != o) continue;
      int k = pullProfile(c, n - moved);
      if (k > 0)
      {
        to.addProfile(new Creature(c.getRace(), o), k);
        to.demographics.addAdults(demographics.removeAdultsMovingTo(k, to.demographics));
        moved += k;
      }
    }
    return moved;
  }

  // Move up to 'n' children to 'to'. Returns how many moved.
  public int transferChildren(Population to, int n)
  {
    int k = Math.min(n, getChildCount());
    to.demographics.addChildren(demographics.removeChildren(k));
    return k;
  }

  public Population(int pop)
  {
    this.creatures = new LinkedHashMap<Creature, Integer>();
    if (pop > 0)
    {
      populate_default_profiles(pop);
    }
  }
  // Fixed number of creatures
  public Population(HashMap<Creature.Race, Integer> profile)
  {
    this.creatures = new LinkedHashMap<Creature, Integer>();
    populate_profile(profile);
  }
  // Percentage of population multiplied by the scale provided
  // public Population(HashMap<Race, Double> profile, int scale)
  // {
  //   this.creatures = new LinkedHashMap<Creature, Integer>();
  //   // populate_profile(profile);
  // }

  // A profile is essentially:
  //   race0 - n0 of population
  //   race1 - n1 of population
  //   race2 - n2 of population ...etc
  public void populate_profile(HashMap<Creature.Race, Integer> map)
  {
    // First layer focuses on race
    for (Map.Entry<Creature.Race, Integer> entry : map.entrySet())
    {
      pushCreature(new Creature(entry.getKey()), entry.getValue());
    }
  }
  // Based on Welsh Piper stats
  public void populate_default_profiles(int pop)
  {
    Random rand = Sim.rng;
    int remaining = pop;
    Creature c = new Creature(Creature.Race.HUMAN);
    Map<Occupation, Double> occupation_rate = c.occupation_rate;
    // Apply head nobility, range 3-10 + added nobility
    remaining -= rand.nextInt(11 - 3) + 3;
    pushCreature(new Creature(Creature.Race.HUMAN, Occupation.NOBLE), pop - remaining + (int)(occupation_rate.get(Occupation.NOBLE) * remaining));
    // Apply freeholders
    for (Map.Entry<Occupation, Double> entry : occupation_rate.entrySet())
    {
      Occupation o = entry.getKey();
      // Multiply rate by total population => actual number
      Double new_c = entry.getValue() * pop;
      // if pop = 2100, and rate = 1/1500, we are guaranteed 1.
      //  There is a 2100 - 1500 = 600 => 40% chance of another
      if (new_c > 0.0)
      {
        int rate = (int)(1.0 / entry.getValue());
        Double chance = new_c - new_c.intValue();
        // Rand (0-1500) < 2100-1500 == 600
        // System.out.println(rate + " " + new_c + " " + pop + " " + chance);
        if (rand.nextInt(pop) < pop * chance) new_c += 1.0;

        if (new_c.intValue() > 0)
        {
          // Add new creature (race + occ) * new_c into creatures map
          pushCreature(new Creature(Creature.Race.HUMAN, o), new_c.intValue());
          remaining -= new_c.intValue();
        }
      }
    }
    int num_citizens = remaining;
    num_citizens = (int)(num_citizens / 1.5);
    pushCreature(new Creature(Creature.Race.HUMAN, Occupation.PEASANT), remaining - num_citizens);
    pushCreature(new Creature(Creature.Race.HUMAN, Occupation.LABORER), num_citizens);
  }

  // Everyone: adults and children
  public int getPopulation()
  {
    return getAdultCount() + getChildCount();
  }

  public void wipeOutPopulation()
  {
    creatures = null;
    creatures = new LinkedHashMap<Creature, Integer>();
    demographics.clear();
  }

  public void setRandomnessOverride(Boolean b)
  {
    randomness_override = b;
  }

  public void printPopulation()
  {
    Creature c;
    System.out.println("TOTAL : " + getPopulation());
    for (Map.Entry<Creature, Integer> entry : creatures.entrySet())
    {
      c = entry.getKey();
      System.out.println(entry.getValue() + " " + c.toString());
    }
    System.out.println("");
  }

  // Return entire creature list
  public Map<Creature, Integer> getCreatureList()
  {
    return creatures;
  }

  // Return creatures with the same Occupation specified that exist in
  // the creatures map.
  // NOTE - What is returned is a copy of what exists in the map
  public Map<Creature, Integer> getCreatureList(Occupation o)
  {
    if (o == null)
    {
      System.out.println("ERROR - Invalid Occupation in query getCreatureList().");
      return null;
    }
    Map<Creature, Integer> found = new LinkedHashMap<Creature, Integer>();
    Creature c;
    for (Map.Entry<Creature, Integer> entry : creatures.entrySet())
    {
      if (entry != null)
      {
        c = entry.getKey();
        // Found a creature with the same occupation, so add it to the map
        if (c.getOccupation() == o)
        {
          found.put(new Creature(c.getRace(), o), entry.getValue());
        }
      }
    }
    return found;
  }

  // Find number of instances of a particular Occupation
  public int queryNumOfOccupation(Occupation o)
  {
    if (o == null)
    {
      System.out.println("ERROR - Invalid Occupation in queryNumOfOccupation().");
      return -1;
    }
    int found = 0;
    Creature c;
    for (Map.Entry<Creature, Integer> entry : creatures.entrySet())
    {
      if (entry != null)
      {
        c = entry.getKey();
        // Found a creature with the same occupation, so add it to the map
        if (c.getOccupation() == o)
        {
          found += entry.getValue();
        }
      }
    }
    return found;
  }

  // Return a creature which is considered 'equal' to the queried
  private Creature fetchCreature(Creature query)
  {
    // If the given query is actually the correct Creature instance (at
    //  the same memory address), just return the query
    if (creatures.get(query) != null)
    {
      return query;
    }
    Creature c;
    for (Map.Entry<Creature, Integer> entry : creatures.entrySet())
    {
      if (entry != null)
      {
        c = entry.getKey();
        if (c.equals(query))
        {
          return c;
        }
      }
    }
    return null;
  }
  // Remove 'n' number of creatures and return them. Their ages are taken
  //  evenly from all adults.
  public Map<Creature, Integer> pullCreature(Creature c, int n)
  {
    Map<Creature, Integer> pulled = pullCreatureProfile(c, n);
    if (pulled != null)
    {
      for (int k : pulled.values()) demographics.removeAdults(k);
    }
    return pulled;
  }

  // Remove up to 'n' from profile 'c' (Demographics untouched). Returns how many.
  private int pullProfile(Creature c, int n)
  {
    Map<Creature, Integer> pulled = pullCreatureProfile(c, n);
    int k = 0;
    if (pulled != null) for (int v : pulled.values()) k += v;
    return k;
  }

  private Map<Creature, Integer> pullCreatureProfile(Creature c, int n)
  {
    int num_available;
    Creature actual = fetchCreature(c);
    Map<Creature, Integer> valid_creatures = new LinkedHashMap<Creature, Integer>();
    if (actual != null)
    {
      num_available = creatures.get(actual);
      // Remove n creatures since we have greater than n available 
      if (num_available > n)
      {
        creatures.put(actual, num_available - n);
        valid_creatures.put(actual, n);
      }
      // Otherwise return whatever we have left and remove creature key
      else
      {
        creatures.remove(actual);
        valid_creatures.put(actual, num_available);
      }
      return valid_creatures;
    }
    return null;
  }
  // Add 'n' number of creatures, as adults with the usual mix of ages and
  //  half men, half women
  public void pushCreature(Creature c, int n)
  {
    if (n <= 0) return;
    addProfile(c, n);
    demographics.addAdultsDefault(n);
  }

  // Add 'n' to profile 'c' (Demographics untouched)
  private void addProfile(Creature c, int n)
  {
    if (n <= 0) return;
    Creature actual = fetchCreature(c);
    // If creature doesn't exist, just add n
    if (actual == null)
    {
      creatures.put(c, n);
    }
    // Otherwise overwrite the table with current value + n
    else
    {
      creatures.put(actual, creatures.get(actual) + n);
    }
  }
  // Split current creatures 'old' into 'n' 'new' creatures in the same population
  public int splitCreature(Creature old_c, Creature new_c, int n)
  {
    // Get current number of old creature entries
    int number_old;
    Creature old_actual = fetchCreature(old_c);
    Creature new_actual = fetchCreature(new_c);
    // Verify 'n' is half-valid
    if (n < 1)
    {
      System.out.println("ERROR: Attempted to split creatures of non-positive value");
      return -1;
    }
    // Verify we don't split some race into another
    if (old_c.getRace() != new_c.getRace())
    {
      System.out.println("ERROR: Attempted to split creatures of non-compatible races");
      return -1;
    }
    // Verify the old creature actually exists
    if (old_actual != null)
    {
      number_old = creatures.get(old_actual);
      if (number_old > n)
      {
        // Add 'n' new creatures to hashtable
        // If the new creature already exists, just add to it
        if (new_actual != null)
        {
          creatures.put(new_actual, creatures.get(new_actual) + n);
        }
        // Otherwise simply add the new entry
        else
        {
          creatures.put(new_c, n);
        }
        // Set 'number_old' - 'n' old creatures to hashtable
        creatures.put(old_actual, number_old - n);
        return n;
      }
      else
      {
        if (new_actual != null)
        {
          creatures.put(new_actual, creatures.get(new_actual) + number_old);
        }
        else
        {
          // Add 'number_old' new creatures to hashtable
          creatures.put(new_c, number_old);
        }
        // Destroy old creature entry
        creatures.remove(old_actual);
        return number_old;
      }
    }
    return -1;
  }
  // Combine the secondary creature into the first
  // Cannot combine creatures of different races
  public Boolean combineCreatures(Creature primary, Creature secondary, int n)
  {
    int num_prime;
    int num_second;
    Creature primary_actual = fetchCreature(primary);
    Creature secondary_actual = fetchCreature(secondary);
    // Verify 'n' is half-valid
    if (n < 1)
    {
      System.out.println("ERROR: Attempted to combines creatures of non-positive value");
      return false;
    }
    if (primary.getRace() != secondary.getRace())
    {
      System.out.println("ERROR: Attempted to combine creatures of non-compatible races");
      return false;
    }
    if (primary_actual != null && secondary_actual != null)
    {
      num_prime = creatures.get(primary_actual);
      num_second = creatures.get(secondary_actual);
      // We don't have enough secondary entries!
      if (n > num_second)
      {
        creatures.remove(secondary_actual);
        creatures.put(primary_actual, num_prime + num_second);
      }
      else
      {
        creatures.put(secondary_actual, num_second - n);
        creatures.put(primary_actual, num_prime + n);
      }
      return true;
    }
    System.out.println("ERROR: One or more creatures do not exist. Cannot combine");
    return false;
  }
  // Split population and return new one
  // First remove creatures from current population and then add to new one
  public Population splitPopulation(Map<Creature, Integer> pull_creatures)
  {
    Population new_pop = new Population();
    Map<Creature, Integer> creature_entry = new LinkedHashMap<Creature, Integer>();
    if (pull_creatures == null)
    {
      System.out.println("ERROR: Invalid creature list. Cannot split population!");
      return null;
    }
    else
    {
      for (Map.Entry<Creature, Integer> entry : pull_creatures.entrySet())
      {
        // Remove the creatures from the active population
        // NOTE - Rather than shoving the entry data into the pushCreature call,
        //  we get a key value pair in case not all  of the 'n' number of
        //  creatures exist. Cannot assume we can pull all 'n' creatures 'c'
        creature_entry = pullCreatureProfile(entry.getKey(), entry.getValue());
        if (creature_entry == null) continue;
        // Add the entry to the new population, ages and all
        for (Map.Entry<Creature, Integer> sub_entry : creature_entry.entrySet())
        {
          new_pop.addProfile(sub_entry.getKey(), sub_entry.getValue());
          new_pop.demographics.addAdults(demographics.removeAdultsMovingTo(sub_entry.getValue(), new_pop.demographics));
          break;
        }
      }
    }
    return new_pop;
  }
  // Merge population 'p' into the current population
  // NOTE - This method DOES NOT remove p's information
  public Boolean absorbPopulation(Population p)
  {
    Map<Creature, Integer> new_creatures = p.getCreatureList();
    if (new_creatures == null)
    {
      System.out.println("ERROR: Invalid population 'p'. Cannot absorb!");
      return false;
    }
    else
    {
      for (Map.Entry<Creature, Integer> entry : new_creatures.entrySet())
      {
        addProfile(entry.getKey(), entry.getValue());
      }
      // Everyone's ages, and their children
      demographics.addAll(p.demographics);
    }
    return true;
  }
  // TODO - Integrate isValidConversion logic in Tile.java
  // Change 'n' number of 'c' creatures' occupations to 'o'
  public int modifyOccupation(Creature c, Occupation o, int n)
  {
    return splitCreature(c, new Creature(c.getRace(), o), n);
  }

  public int modifyOccupation(Occupation old_o, Occupation new_o, int n)
  {
    if (old_o == null || new_o == null || n < 1)
    {
      System.out.println("ERROR - Invalid input params for modifyOccupation.");
      return -1;
    }
    int leftover = n;
    // Loop through the creatures, and if any share the same Occupation as old_o,
    // then execute the modifyOccupation method to change them. Whatever wasn't changed
    // will be used in the next iteration in the for loop
    Map<Creature, Integer> found = new LinkedHashMap<Creature, Integer>();
    for (Map.Entry<Creature, Integer> entry : creatures.entrySet())
    {
      if (entry != null)
      {
        // Found a creature with the same occupation, so add it to the map
        if (entry.getKey().getOccupation() == old_o)
        {
          found.put(new Creature(entry.getKey().getRace(), old_o), entry.getValue());
        }
      }
    }
    // To avoid concurrency issues, based on what's in the 'found' map, call the
    // appropriate modifyOccupation method.
    for (Map.Entry<Creature, Integer> entry : found.entrySet())
    {
      if (entry != null)
      {
        leftover -= modifyOccupation(entry.getKey(), new_o, leftover);
      }
      if (leftover < 1)
      {
        break;
      }
    }
    return n - leftover;
  }

  // Increase or decrease population based on creature-related items
  //  and tile information. Also supports Occupations changing randomly
  //  to support micro-evolution.
  public int update(double tax_rate, int inf)
  {
    Map<Creature, Integer> removed = new LinkedHashMap<Creature, Integer>();
    Creature c;
    int c_n;
    int c_new_n;
    // Per-tick taxes are fractional (e.g. a peasant pays ~0.006 CP/week), so
    //  sum them exactly and round once at the end.
    double tax_collected = 0.0;
    // Update each individual creature profile based on tile values
    for (Map.Entry<Creature, Integer> entry : creatures.entrySet())
    {
      c = entry.getKey();
      c_n = entry.getValue();
      // Call update on creature and receive new amount
      c_new_n = c.update(tax_rate, c_n, inf);
      // Track tax collected
      tax_collected += c.getTax() * c_n;

      if (!randomness_override)
      {
        // Replace old number with new
        if (c_new_n > 0)
        {
          creatures.put(c, c_new_n);
        }
        else
        {
          // If the creature dies, just add their wealth to tax collected
          // TODO - Find a better way to distribute the wealth
          // NOTE - Wealth is per-capita, so multiply by how many there were
          tax_collected += Math.max(0.0, c.getWealth()) * c_n;
          removed.put(c, 0);
        }
      }
    }
    // Remove creatures queued to be removed
    for (Map.Entry<Creature, Integer> entry : removed.entrySet())
    {
      creatures.remove(entry.getKey());
    }
    // A week of life: deaths by age, births, birthdays (see Demographics)
    if (!randomness_override)
    {
      Map<Occupation, Integer> jobs = new EnumMap<Occupation, Integer>(Occupation.class);
      for (Map.Entry<Creature, Integer> entry : creatures.entrySet())
      {
        jobs.merge(entry.getKey().getOccupation(), entry.getValue(), Integer::sum);
      }
      Map<Occupation, Integer> grown_up = new EnumMap<Occupation, Integer>(Occupation.class);
      int adult_deaths = demographics.step(inf, jobs, grown_up);
      removeProfilesProportionally(adult_deaths);
      // Children who came of age take up their parent's Occupation. Skilled
      //  ones work as LABORERs until their apprenticeship starts.
      for (Map.Entry<Occupation, Integer> g : grown_up.entrySet())
      {
        if (UNSKILLED.contains(g.getKey()))
        {
          addProfile(new Creature(Creature.Race.HUMAN, g.getKey()), g.getValue());
        }
        else
        {
          addProfile(new Creature(Creature.Race.HUMAN, Occupation.LABORER), g.getValue());
          apprentices.merge(g.getKey(), g.getValue(), Integer::sum);
        }
      }
    }
    // Evolve the Occupations
    if (!randomness_override)
    {
      micro_evolve();
    }

    return Sim.roundStochastic(tax_collected);
  }

  // Helper function that changes Occupations randomly.
  // Each creature profile has a 1 / EVOLVE_RATE chance per YEAR of having
  //  1 + (1 / EVOLVE_RATE) of its members switch to a random Occupation they
  //  are allowed to convert into. The annual chance is converted to a weekly
  //  one so the yearly behavior doesn't depend on the tick length.
  public void micro_evolve()
  {
    Random r = Sim.rng;
    double chance = Sim.chancePerTick(1.0 / EVOLVE_RATE);
    Occupation[] all_occupations = Occupation.values();
    // Decide every change first, then apply them. Modifying the creatures
    //  map while iterating over it is what previously limited us to one
    //  change per update.
    Map<Creature, Occupation> changes = new LinkedHashMap<Creature, Occupation>();
    for (Map.Entry<Creature, Integer> entry : creatures.entrySet())
    {
      if (r.nextDouble() >= chance)
      {
        continue;
      }
      Occupation occFrom = entry.getKey().getOccupation();
      // Collect every Occupation this one can validly convert into and pick
      //  one at random.
      ArrayList<Occupation> options = new ArrayList<Occupation>();
      for (Occupation candidate : all_occupations)
      {
        if (candidate != occFrom && OccupationManager.isValidConversion(candidate, occFrom))
        {
          options.add(candidate);
        }
      }
      // Nothing this Occupation can become, move on with our lives
      if (options.isEmpty())
      {
        continue;
      }
      changes.put(entry.getKey(), options.get(r.nextInt(options.size())));
    }
    for (Map.Entry<Creature, Occupation> change : changes.entrySet())
    {
      Creature from = change.getKey();
      Integer count = creatures.get(from);
      if (count == null)
      {
        continue;
      }
      // Number of this particular creature that will change
      int num_changed = Math.min(count, (int)(1.0 + count * (1.0 / EVOLVE_RATE)));
      modifyOccupation(from, change.getValue(), num_changed);
    }
  }

  // Just test stuff
  public static void main(String[] args)
  {
    int passes = 0;
    HashMap<Creature.Race, Integer> profile = new HashMap<Creature.Race, Integer>();
    profile.put(Creature.Race.HUMAN, 1000);
    profile.put(Creature.Race.ELF, 50);
    // Basic initialization
    Population pop = new Population(profile);
    pop.printPopulation();
    if (pop.getPopulation() == 1050) passes++;
    // Test pull
    System.out.println("====TEST PULL====");
    Creature pull_c_1 = new Creature(Creature.Race.ELF, Occupation.LUMBERJACK);
    pop.pullCreature(pull_c_1, 20);
    pop.printPopulation();
    if (pop.getPopulation() == 1030) passes++;
    // Test push
    System.out.println("====TEST PUSH====");
    Creature push_c_1 = new Creature(Creature.Race.HUMAN, Occupation.PEASANT);
    pop.pushCreature(push_c_1, 20);
    pop.printPopulation();
    if (pop.getPopulation() == 1050) passes++;
    pop.pushCreature(push_c_1, 30);
    pop.printPopulation();
    if (pop.getPopulation() == 1080) passes++;
    // Test split
    System.out.println("====TEST SPLIT====");
    Creature split_c_1 = new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK);
    Creature split_c_2 = new Creature(Creature.Race.HUMAN, Occupation.PEASANT);
    pop.splitCreature(split_c_1, split_c_2, 100);
    pop.printPopulation();
    if (pop.getPopulation() == 1080) passes++;
    Creature split_c_3 = new Creature(Creature.Race.DWARF, Occupation.MINER);
    pop.splitCreature(split_c_1, split_c_3, 50);
    Creature split_c_4 = new Creature(Creature.Race.ELF, Occupation.MERCHANT);
    pop.splitCreature(pull_c_1, split_c_4, 0);
    pop.splitCreature(pull_c_1, split_c_4, 140);
    pop.printPopulation();
    // Test combining
    System.out.println("====TEST COMBINING====");
    Creature combine_c_1 = new Creature(Creature.Race.HUMAN, Occupation.LUMBERJACK);
    Creature combine_c_2 = new Creature(Creature.Race.HUMAN, Occupation.PEASANT);
    Creature combine_c_3 = new Creature(Creature.Race.HUMAN, Occupation.MINER);
    pop.combineCreatures(combine_c_1, combine_c_2, 100);
    pop.printPopulation();
    if (pop.getPopulation() == 1080) passes++;
    // Test occupation modification
    System.out.println("====TEST MODIFY OCCUPATION====");
    pop.modifyOccupation(combine_c_1, Occupation.MINER, 100);
    pop.printPopulation();
    if (pop.getPopulation() == 1080) passes++;
    pop.pushCreature(new Creature(Creature.Race.DWARF, Occupation.MINER), 120);
    pop.printPopulation();
    if (pop.modifyOccupation(Occupation.MINER, Occupation.PEASANT, 200) == 200) passes++;
    if (pop.getPopulation() == 1200) passes++;
    pop.printPopulation();
    // Test splitting
    System.out.println("====TEST SPLIT====");
    Map<Creature, Integer> splitMap = new LinkedHashMap<Creature, Integer>();
    splitMap.put(combine_c_1, 450);
    splitMap.put(split_c_4, 15);
    Population pop2 = pop.splitPopulation(splitMap);
    if (pop.getPopulation() == 615) passes++;
    if (pop2.getPopulation() == 465) passes++;
    pop.printPopulation();
    pop2.printPopulation();
    // Test absorption
    System.out.println("====TEST ABSORB====");
    if (pop.absorbPopulation(pop2)) passes++;
    if (pop.getPopulation() == 1080) passes++;
    if (pop2.getPopulation() == 465) passes++;
    pop.printPopulation();
    pop2.printPopulation();

    // Test update
    System.out.println("====TEST UPDATE====");
    pop.printPopulation();
    for (int i = 0; i < 50; i++)
    {
      pop.update(.1, i);
      // pop.printPopulation();
    }
    pop.printPopulation();

    System.out.println("TESTS PASSED : [" + passes + "/12]");
  }
}
