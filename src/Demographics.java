import java.util.*;

// Ages and sexes of a Population.
//
// Adults (ADULT_AGE and over) are counted by sex and year of age; they are
// the people in the Population's occupation profiles. Children are counted by
// sex, age, and the Occupation they will follow (their parent's). Children
// eat but don't work.
//
// Each week (step): people die at their age's rate, couples have children,
// and once every 52 weeks everyone turns a year older. Children who reach
// ADULT_AGE join the workforce in their parent's Occupation (see Population).
//
// RATES
//  Taken from Statistics.xlsx (rows 2-17) and adjusted ("massaged") so the
//  numbers hang together:
//  - DEATH_RATE by age bracket. The sheet's "% survive 1 year within"
//    columns kill adults so fast (10%/yr in their 50s, 15% in their 60s)
//    that a village can only hold steady with half its people children,
//    and its own birth and death totals (2.8% born vs 3.4-4.3% dying a
//    year) shrink every village. Retuned (2026-11) to a pre-modern life
//    table instead: 2.5%/yr for children (70% reach 14), around 1-2%/yr
//    for adults up to 50, then rising steeply. Life expectancy at birth is
//    about 41, and people who reach adulthood usually see their 50s-60s.
//  - AGE_SHARE, the starting age mix, from the sheet's population shares.
//    The sheet has 20% of people aged 14-17 (only 4 years), which leaves a
//    spike; it was cut to 8% and the rest spread over the adult years.
//  - FERTILITY is the chance a couple (woman 18-45) has a child in a year.
//    0.17 makes a well-fed village grow about 1% a year in the long run,
//    with about 3.2% of people born each year (the sheet expects 2.8%).
//    Children then settle at about 36% of people, against the sheet's
//    20.8%: with a pre-modern death rate for children, no growing
//    population has as few children as the sheet. Starting villages still
//    use the sheet's mix (AGE_SHARE) and drift towards ~36% over decades.
// TODO - Races: all of this uses human rates.
public class Demographics implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  public static final int MALE = 0;
  public static final int FEMALE = 1;
  // Age children join the workforce
  public static final int ADULT_AGE = 14;
  public static final int MAX_AGE = 99;
  // Ages couples can have children
  public static final int MOTHER_MIN_AGE = 18;
  public static final int MOTHER_MAX_AGE = 45;
  public static final int FATHER_MIN_AGE = 18;
  // Chance a couple has a child in a year
  public static final double FERTILITY = 0.17;

  // Age brackets (first age in each) with the yearly chance of dying, and
  //  the share of people in each bracket when a population is created
  public static final int[] BRACKET_START = { 0, 14, 18, 26, 31, 41, 51, 61, 71, 81 };
  public static final double[] DEATH_RATE = { 0.025, 0.008, 0.010, 0.012, 0.014, 0.018, 0.030, 0.060, 0.120, 0.250 };
  public static final double[] AGE_SHARE = { 20.8, 8.0, 22.0, 18.0, 15.0, 9.0, 5.0, 1.5, 0.5, 0.2 };

  // adults[sex][age], for ages ADULT_AGE..MAX_AGE
  private final int[][] adults = new int[2][MAX_AGE + 1];
  // children[future occupation][sex][age], for ages 0..ADULT_AGE-1
  private final Map<Occupation, int[][]> children = new EnumMap<Occupation, int[][]>(Occupation.class);
  // Weeks since everyone last turned a year older
  private int weeks_since_birthday = 0;

  // Totals since the last call to drainCounts(): births, deaths of old age
  //  and sickness (not starvation or travel), and children who came of age
  private int births = 0;
  private int natural_deaths = 0;
  private int came_of_age = 0;

  public static int bracketOf(int age)
  {
    int b = 0;
    for (int i = 0; i < BRACKET_START.length; i++)
    {
      if (age >= BRACKET_START[i]) b = i;
    }
    return b;
  }

  public static double deathRate(int age)
  {
    return DEATH_RATE[bracketOf(age)];
  }

  // ---------------------------------------------------------------------
  // Counts
  // ---------------------------------------------------------------------

  public int adultCount()
  {
    int n = 0;
    for (int s = 0; s < 2; s++)
      for (int a = ADULT_AGE; a <= MAX_AGE; a++)
        n += adults[s][a];
    return n;
  }

  public int childCount()
  {
    int n = 0;
    for (int[][] c : children.values())
      for (int s = 0; s < 2; s++)
        for (int a = 0; a < ADULT_AGE; a++)
          n += c[s][a];
    return n;
  }

  public int total()
  {
    return adultCount() + childCount();
  }

  // People of 'sex' aged 'from' to 'to' (inclusive), children included
  public int count(int sex, int from, int to)
  {
    int n = 0;
    for (int a = Math.max(0, from); a <= Math.min(MAX_AGE, to); a++)
    {
      if (a >= ADULT_AGE) n += adults[sex][a];
      else for (int[][] c : children.values()) n += c[sex][a];
    }
    return n;
  }

  // Children by the Occupation they'll take up
  public Map<Occupation, Integer> childrenByFutureOccupation()
  {
    Map<Occupation, Integer> out = new EnumMap<Occupation, Integer>(Occupation.class);
    for (Map.Entry<Occupation, int[][]> e : children.entrySet())
    {
      int n = 0;
      for (int s = 0; s < 2; s++)
        for (int a = 0; a < ADULT_AGE; a++)
          n += e.getValue()[s][a];
      if (n > 0) out.put(e.getKey(), n);
    }
    return out;
  }

  // { births, natural deaths, came of age } since the last call
  public int[] drainCounts()
  {
    int[] out = { births, natural_deaths, came_of_age };
    births = 0;
    natural_deaths = 0;
    came_of_age = 0;
    return out;
  }

  // ---------------------------------------------------------------------
  // Adding and removing people
  // ---------------------------------------------------------------------

  // Add 'n' adults with the usual starting mix of ages, half men and half
  //  women. Deterministic (no randomness), so tests and runs are repeatable.
  public void addAdultsDefault(int n)
  {
    if (n <= 0) return;
    double[] weights = new double[MAX_AGE + 1];
    for (int a = ADULT_AGE; a <= MAX_AGE; a++)
    {
      int b = bracketOf(a);
      int end = b + 1 < BRACKET_START.length ? BRACKET_START[b + 1] : MAX_AGE + 1;
      weights[a] = AGE_SHARE[b] / (end - BRACKET_START[b]);
    }
    int women = n / 2;
    int men = n - women;
    int[] m = spread(men, weights);
    int[] w = spread(women, weights);
    for (int a = 0; a <= MAX_AGE; a++)
    {
      adults[MALE][a] += m[a];
      adults[FEMALE][a] += w[a];
    }
  }

  public void addAdults(int[][] cells)
  {
    for (int s = 0; s < 2; s++)
      for (int a = 0; a <= MAX_AGE; a++)
        adults[s][a] += cells[s][a];
  }

  // Remove 'n' adults picked at random, so on average in proportion to
  //  every sex and age. Returns who was removed (so they can be added
  //  somewhere else).
  public int[][] removeAdults(int n)
  {
    int[][] removed = new int[2][MAX_AGE + 1];
    int total = adultCount();
    n = Math.min(n, total);
    if (n <= 0) return removed;
    double[] w = new double[2 * (MAX_AGE + 1)];
    for (int s = 0; s < 2; s++)
      for (int a = 0; a <= MAX_AGE; a++)
        w[s * (MAX_AGE + 1) + a] = adults[s][a];
    int[] take = sample(n, w);
    for (int s = 0; s < 2; s++)
      for (int a = 0; a <= MAX_AGE; a++)
      {
        int k = take[s * (MAX_AGE + 1) + a];
        adults[s][a] -= k;
        removed[s][a] = k;
      }
    return removed;
  }

  // Remove 'n' adults who are moving to 'dest' (expedition, new hamlet):
  //  people move as families, so each one is the sex 'dest' has fewer of
  //  (if any are left here), and of a random age. Returns who was removed.
  public int[][] removeAdultsMovingTo(int n, Demographics dest)
  {
    int[][] removed = new int[2][MAX_AGE + 1];
    int men = dest.count(MALE, ADULT_AGE, MAX_AGE);
    int women = dest.count(FEMALE, ADULT_AGE, MAX_AGE);
    for (int k = 0; k < n; k++)
    {
      int left_m = count(MALE, ADULT_AGE, MAX_AGE);
      int left_f = count(FEMALE, ADULT_AGE, MAX_AGE);
      if (left_m + left_f == 0) break;
      int sex = men <= women ? MALE : FEMALE;
      if (sex == MALE && left_m == 0) sex = FEMALE;
      if (sex == FEMALE && left_f == 0) sex = MALE;
      double[] w = new double[MAX_AGE + 1];
      for (int a = 0; a <= MAX_AGE; a++) w[a] = adults[sex][a];
      int[] take = sample(1, w);
      for (int a = 0; a <= MAX_AGE; a++)
      {
        if (take[a] > 0)
        {
          adults[sex][a]--;
          removed[sex][a]++;
        }
      }
      if (sex == MALE) men++;
      else women++;
    }
    return removed;
  }

  // Remove 'n' children picked at random. Returns who was removed.
  public Map<Occupation, int[][]> removeChildren(int n)
  {
    Map<Occupation, int[][]> removed = new EnumMap<Occupation, int[][]>(Occupation.class);
    n = Math.min(n, childCount());
    if (n <= 0) return removed;
    ArrayList<Occupation> keys = new ArrayList<Occupation>(children.keySet());
    int cells = 2 * ADULT_AGE;
    double[] w = new double[keys.size() * cells];
    for (int k = 0; k < keys.size(); k++)
      for (int s = 0; s < 2; s++)
        for (int a = 0; a < ADULT_AGE; a++)
          w[k * cells + s * ADULT_AGE + a] = children.get(keys.get(k))[s][a];
    int[] take = sample(n, w);
    for (int k = 0; k < keys.size(); k++)
    {
      int[][] from = children.get(keys.get(k));
      int[][] out = new int[2][ADULT_AGE];
      for (int s = 0; s < 2; s++)
        for (int a = 0; a < ADULT_AGE; a++)
        {
          int t = take[k * cells + s * ADULT_AGE + a];
          from[s][a] -= t;
          out[s][a] = t;
        }
      removed.put(keys.get(k), out);
    }
    return removed;
  }

  public void addChildren(Map<Occupation, int[][]> cells)
  {
    for (Map.Entry<Occupation, int[][]> e : cells.entrySet())
    {
      int[][] to = children.computeIfAbsent(e.getKey(), k -> new int[2][ADULT_AGE]);
      for (int s = 0; s < 2; s++)
        for (int a = 0; a < ADULT_AGE; a++)
          to[s][a] += e.getValue()[s][a];
    }
  }

  // Add everyone in 'other' (copied; 'other' is unchanged)
  public void addAll(Demographics other)
  {
    addAdults(other.adults);
    addChildren(other.children);
  }

  public void clear()
  {
    for (int[] row : adults) Arrays.fill(row, 0);
    children.clear();
  }

  // Each person dies with chance 'p'. Returns { adult deaths, child deaths };
  //  the caller removes the dead adults from its occupation profiles.
  public int[] killEach(double p)
  {
    int adult_deaths = 0;
    int child_deaths = 0;
    if (p <= 0.0) return new int[] { 0, 0 };
    for (int s = 0; s < 2; s++)
      for (int a = ADULT_AGE; a <= MAX_AGE; a++)
      {
        int dead = binomial(adults[s][a], p);
        adults[s][a] -= dead;
        adult_deaths += dead;
      }
    for (int[][] c : children.values())
      for (int s = 0; s < 2; s++)
        for (int a = 0; a < ADULT_AGE; a++)
        {
          int dead = binomial(c[s][a], p);
          c[s][a] -= dead;
          child_deaths += dead;
        }
    return new int[] { adult_deaths, child_deaths };
  }

  // ---------------------------------------------------------------------
  // A week of life
  // ---------------------------------------------------------------------

  // One week: deaths by age, births, and (every 52 weeks) birthdays.
  //  'infrastructure' lowers the death rate a little (1% per level), as
  //  before. 'parent_jobs' is how many adults follow each Occupation; a
  //  newborn follows one of them, picked in proportion.
  // Returns adult deaths (the caller removes them from its profiles) and
  //  fills 'came_of_age_by_job' with children who turned ADULT_AGE.
  public int step(int infrastructure, Map<Occupation, Integer> parent_jobs, Map<Occupation, Integer> came_of_age_by_job)
  {
    double health = 1.0 - Math.max(0, infrastructure) / 100.0;
    int adult_deaths = 0;
    // [1] Deaths
    for (int s = 0; s < 2; s++)
      for (int a = ADULT_AGE; a <= MAX_AGE; a++)
      {
        int dead = Sim.roundStochastic(adults[s][a] * Sim.perTick(deathRate(a)) * health);
        dead = Math.min(dead, adults[s][a]);
        adults[s][a] -= dead;
        adult_deaths += dead;
      }
    int child_deaths = 0;
    for (int[][] c : children.values())
      for (int s = 0; s < 2; s++)
        for (int a = 0; a < ADULT_AGE; a++)
        {
          int dead = Math.min(c[s][a], Sim.roundStochastic(c[s][a] * Sim.perTick(deathRate(a)) * health));
          c[s][a] -= dead;
          child_deaths += dead;
        }
    natural_deaths += adult_deaths + child_deaths;

    // [2] Births: one chance per couple
    int mothers = count(FEMALE, MOTHER_MIN_AGE, MOTHER_MAX_AGE);
    int fathers = count(MALE, FATHER_MIN_AGE, MAX_AGE);
    int couples = Math.min(mothers, fathers);
    int born = Sim.roundStochastic(couples * Sim.perTick(FERTILITY));
    int parents_total = 0;
    for (int n : parent_jobs.values()) parents_total += n;
    for (int i = 0; i < born && parents_total > 0; i++)
    {
      int sex = Sim.rng.nextDouble() < 0.5 ? MALE : FEMALE;
      int pick = Sim.rng.nextInt(parents_total);
      Occupation job = null;
      for (Map.Entry<Occupation, Integer> e : parent_jobs.entrySet())
      {
        pick -= e.getValue();
        if (pick < 0)
        {
          job = e.getKey();
          break;
        }
      }
      children.computeIfAbsent(job, k -> new int[2][ADULT_AGE])[sex][0]++;
      births++;
    }

    // [3] Birthdays
    weeks_since_birthday++;
    if (weeks_since_birthday >= Sim.WEEKS_PER_YEAR)
    {
      weeks_since_birthday = 0;
      for (int s = 0; s < 2; s++)
      {
        adults[s][MAX_AGE] += adults[s][MAX_AGE - 1];
        for (int a = MAX_AGE - 1; a > ADULT_AGE; a--) adults[s][a] = adults[s][a - 1];
        adults[s][ADULT_AGE] = 0;
      }
      for (Map.Entry<Occupation, int[][]> e : children.entrySet())
      {
        int[][] c = e.getValue();
        for (int s = 0; s < 2; s++)
        {
          int grown = c[s][ADULT_AGE - 1];
          for (int a = ADULT_AGE - 1; a > 0; a--) c[s][a] = c[s][a - 1];
          c[s][0] = 0;
          if (grown > 0)
          {
            adults[s][ADULT_AGE] += grown;
            came_of_age_by_job.merge(e.getKey(), grown, Integer::sum);
            came_of_age += grown;
          }
        }
      }
    }
    return adult_deaths;
  }

  // ---------------------------------------------------------------------
  // Helpers
  // ---------------------------------------------------------------------

  // Split 'n' over cells in proportion to 'weights' (largest remainder)
  private static int[] spread(int n, double[] weights)
  {
    int[] out = new int[weights.length];
    double sum = 0.0;
    for (double w : weights) sum += w;
    if (n <= 0 || sum <= 0.0) return out;
    double[] rem = new double[weights.length];
    int given = 0;
    for (int i = 0; i < weights.length; i++)
    {
      double exact = n * weights[i] / sum;
      out[i] = (int)Math.floor(exact);
      rem[i] = exact - out[i];
      given += out[i];
    }
    while (given < n)
    {
      int best = 0;
      for (int i = 1; i < rem.length; i++) if (rem[i] > rem[best]) best = i;
      out[best]++;
      rem[best] = -1.0;
      given++;
    }
    return out;
  }

  // Pick 'n' people at random (without replacement) from cells holding
  //  'counts' people each; returns how many were picked from each cell.
  // NOTE - This used to split 'n' in proportion and round, which for a
  //  small group always took the same people from the biggest age/sex
  //  cells: every group that split off a village came out with the same
  //  lopsided mix of men and women, and all young.
  private static int[] sample(int n, double[] counts)
  {
    int[] out = new int[counts.length];
    int[] left = new int[counts.length];
    int total = 0;
    for (int i = 0; i < counts.length; i++)
    {
      left[i] = (int)counts[i];
      total += left[i];
    }
    n = Math.min(n, total);
    for (int k = 0; k < n; k++)
    {
      int pick = Sim.rng.nextInt(total);
      int i = 0;
      while (pick >= left[i])
      {
        pick -= left[i];
        i++;
      }
      left[i]--;
      out[i]++;
      total--;
    }
    return out;
  }

  // Number of successes in 'n' tries with chance 'p'
  private static int binomial(int n, double p)
  {
    int k = 0;
    for (int i = 0; i < n; i++) if (Sim.rng.nextDouble() < p) k++;
    return k;
  }
}
