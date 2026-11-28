import java.util.*;

// Retraining people into a new Occupation takes time and sometimes
// materials. Trainees don't work while training, but still eat.
//
// A path of several steps (e.g. LABORER -> HIRELING -> GUARD) is trained one
// step at a time; each step has the cost of the Occupation being trained
// into. See Tile for how batches of trainees progress each week.
public class Training
{
  public static class Cost implements java.io.Serializable
  {
    private static final long serialVersionUID = 1L;

    public final int weeks;
    // Materials used up per trainee when the step starts
    public final Map<Resource, Integer> materials;

    public Cost(int weeks, Object... materials)
    {
      this.weeks = weeks;
      Map<Resource, Integer> m = new EnumMap<Resource, Integer>(Resource.class);
      for (int i = 0; i < materials.length; i += 2)
      {
        m.put((Resource)materials[i], (Integer)materials[i + 1]);
      }
      this.materials = Collections.unmodifiableMap(m);
    }

    public String toString()
    {
      return weeks + (weeks == 1 ? " week" : " weeks") + (materials.isEmpty() ? "" : " + " + materials);
    }
  }

  // Cost of training into an Occupation (level 1).
  // TODO - Levels: higher levels will take longer to reach, and a teacher of
  //  a higher level will make training faster.
  public static final Cost DEFAULT_COST = new Cost(1);
  public static final Map<Occupation, Cost> costs = new EnumMap<Occupation, Cost>(Occupation.class)
    {{
      put(Occupation.HIRELING, new Cost(1));
      put(Occupation.LABORER, new Cost(1));
      put(Occupation.FARMER, new Cost(1));
      put(Occupation.MILLER, new Cost(1));
      // No tools needed: woodcrafters are who make the first tools
      put(Occupation.WOODCRAFTER, new Cost(2));
      put(Occupation.LUMBERJACK, new Cost(1, Resource.TOOLS, 1));
      put(Occupation.MINER, new Cost(1, Resource.TOOLS, 1));
      put(Occupation.MASON, new Cost(2, Resource.TOOLS, 1));
      put(Occupation.CHARCOALER, new Cost(1));
      put(Occupation.ARMORER, new Cost(4));
      put(Occupation.WEAPONCRAFTER, new Cost(4));
      // A practice weapon, worn out in training
      put(Occupation.GUARD, new Cost(3, Resource.WEAPONS, 1));
      // A ranger's kit
      put(Occupation.SCOUT, new Cost(3, Resource.TOOLS, 1));
      // Snares and slings: anyone can learn quickly
      put(Occupation.HUNTER, new Cost(1));
    }};

  public static Cost costOf(Occupation o)
  {
    Cost c = costs.get(o);
    return c == null ? DEFAULT_COST : c;
  }

  // Occupations people may be pulled from to train for a project. Food
  //  producers (FARMERs, MILLERs) are left alone so nobody goes hungry,
  //  though a path may pass through them.
  public static final List<Occupation> SPARE_WORKERS = Collections.unmodifiableList(Arrays.asList(
    Occupation.LABORER, Occupation.PEASANT, Occupation.HIRELING, Occupation.ADVENTURER));

  // Extra weeks a training step that needs materials counts as, when
  //  choosing a path
  public static final int MATERIAL_PENALTY_WEEKS = 2;

  // Quickest chain of conversions from 'from' to 'to' (using
  //  OccupationManager.can_become), as the list of Occupations to train into
  //  in order, ending with 'to'. Empty if from == to, null if impossible.
  public static List<Occupation> path(Occupation from, Occupation to)
  {
    if (from == to)
    {
      return new ArrayList<Occupation>();
    }
    Map<Occupation, Integer> weeks = new EnumMap<Occupation, Integer>(Occupation.class);
    Map<Occupation, Occupation> prev = new EnumMap<Occupation, Occupation>(Occupation.class);
    PriorityQueue<Occupation> queue = new PriorityQueue<Occupation>((a, b) -> {
      int c = Integer.compare(weeks.get(a), weeks.get(b));
      return c != 0 ? c : a.compareTo(b);
    });
    weeks.put(from, 0);
    queue.add(from);
    while (!queue.isEmpty())
    {
      Occupation o = queue.poll();
      if (o == to) break;
      List<Occupation> next = OccupationManager.can_become.get(o);
      if (next == null) continue;
      for (Occupation n : next)
      {
        // Steps that need materials count as MATERIAL_PENALTY_WEEKS longer,
        //  so a path that needs nothing wins a tie. Otherwise the first
        //  WOODCRAFTER could be routed through LUMBERJACK, which needs TOOLS
        //  that only a WOODCRAFTER can make.
        int w = weeks.get(o) + costOf(n).weeks + (costOf(n).materials.isEmpty() ? 0 : MATERIAL_PENALTY_WEEKS);
        if (!weeks.containsKey(n) || w < weeks.get(n))
        {
          queue.remove(n);
          weeks.put(n, w);
          prev.put(n, o);
          queue.add(n);
        }
      }
    }
    if (!weeks.containsKey(to))
    {
      return null;
    }
    LinkedList<Occupation> out = new LinkedList<Occupation>();
    for (Occupation o = to; o != from; o = prev.get(o))
    {
      out.addFirst(o);
    }
    return out;
  }

  // Total weeks to train along a path
  public static int weeks(List<Occupation> path)
  {
    int total = 0;
    for (Occupation o : path) total += costOf(o).weeks;
    return total;
  }

  // A group of trainees working through a path of conversions.
  public static class Batch implements java.io.Serializable
  {
    private static final long serialVersionUID = 1L;

    // Who this batch is for (e.g. "Project #1"), for display
    public final String owner;
    // The Occupation the trainees end up in
    public final Occupation goal;
    // Their Occupation right now
    public Occupation current;
    // Remaining steps; the first is the one being trained for now
    public final LinkedList<Occupation> remaining;
    public int count;
    public boolean started = false;
    public int weeks_left = 0;
    // Apprentices learning their parent's trade don't need materials (the
    //  parent teaches with their own tools)
    public boolean free_materials = false;

    public Batch(String owner, Occupation from, List<Occupation> path, int count)
    {
      this.owner = owner;
      this.current = from;
      this.remaining = new LinkedList<Occupation>(path);
      this.goal = path.get(path.size() - 1);
      this.count = count;
    }

    public Occupation next()
    {
      return remaining.peekFirst();
    }

    public String toString()
    {
      String step = current + " -> " + next();
      String state;
      if (started) state = " (" + weeks_left + " wk left)";
      else if (free_materials || costOf(next()).materials.isEmpty()) state = " (starts this week)";
      else state = " (waiting for " + costOf(next()).materials + " each)";
      return count + " " + step + state + (next() != goal ? ", then on to " + goal : "") + " for " + owner;
    }
  }
}
