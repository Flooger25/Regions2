import java.util.*;
import java.lang.Math;

public class Creature implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  public enum Race
  {
    HUMAN, ELF, DWARF, ORC
  }

  private static final Map<Race, Integer> life_expectancy =
    new Hashtable<Race, Integer>()
    {{
      put(Race.HUMAN, 80);
      put(Race.ELF, 700);
      put(Race.DWARF, 350);
      put(Race.ORC, 55);
    }};
  
  // Chance that any given member is of a particular occupation
  public static final Map<Occupation, Double> occupation_rate =
    new Hashtable<Occupation, Double>()
    {{
      // Citizens
      // put(Occupation.CITIZEN, 1/1.5)
      put(Occupation.HIRELING, 1.0/254.0);
      // Freeholders
      put(Occupation.LUMBERJACK, 1.0/700.0);
      // put(Occupation.MINER, 1/1000);
      // put(Occupation.FARMER, 1/1000);
      put(Occupation.CHARCOALER, 1.0/400.0);
      put(Occupation.ARMORER, 1.0/1500.0);
      put(Occupation.MASON, 1.0/500.0);
      put(Occupation.MILLER, 1.0/250.0);
      put(Occupation.WEAPONCRAFTER, 1.0/1000.0);
      put(Occupation.WOODCRAFTER, 1.0/300.0);
      // Religion
      put(Occupation.CLERIC, 1.0/120.0);
      put(Occupation.PRIEST, 1.0/3600.0);
      // Law Enforcement
      put(Occupation.LAW_ENFORCEMENT, 1.0/150.0);
      // Nobility
      put(Occupation.NOBLE, 1.0/450.0);
    }};

  // NOTE - Lifstyle is assumed to be half of the income
  // Upkeep is assumed to be 1/3 of the income
  // Total expenditures (before tax) is thus 5/6
  public static final Map<Occupation, Integer> occupation_income =
    new Hashtable<Occupation, Integer>()
    {{
      // Poor
      //  1-5
      // Modest
      //  6-29
      // Comfortable
      //  30-59
      // Wealthy
      //  60-119
      // Aristocratic
      //  300
      put(Occupation.PEASANT, 3);
      put(Occupation.MERCHANT, 120);
      put(Occupation.MINER, 120);
      // Citizens
      // put(Occupation.CITIZEN, 1/1.5)
      put(Occupation.HIRELING, 6);
      put(Occupation.LABORER, 6);
      // Farmers were missing (they earned 1 CP a year, so taxes never paid for
      //  upkeep); a modest wage like a laborer's
      put(Occupation.FARMER, 6);
      // Freeholders
      put(Occupation.LUMBERJACK, 30);
      // put(Occupation.MINER, 1/1000);
      // put(Occupation.FARMER, 1/1000);
      put(Occupation.CHARCOALER, 6);
      put(Occupation.ARMORER, 60);
      put(Occupation.MASON, 30);
      put(Occupation.MILLER, 30);
      put(Occupation.WEAPONCRAFTER, 60);
      put(Occupation.WOODCRAFTER, 30);
      // Religion
      put(Occupation.CLERIC, 30);
      put(Occupation.PRIEST, 60);
      // Law Enforcement
      put(Occupation.LAW_ENFORCEMENT, 30);
      put(Occupation.GUARD, 30);
      put(Occupation.SCOUT, 30);
      put(Occupation.HUNTER, 6);
      // Nobility
      put(Occupation.NOBLE, 120);
    }};

  private Race race;
  private int age;
  private Occupation occupation;
  private double wealth;
  private double income;
  private double cost_of_living;
  private double last_tax_collected;
  // TODO
  // private Statistics stats;
  // arr[age][occupation]
  // Default frequencey of the upper bounded ages
  //                                         13  17  25  30  40 50 60 70   80   ++
  public double[] age_freq = new double[] {20.8, 20, 18, 15, 12, 8, 5, 1, 0.2, 0.1};

  // Occupation + Infrastructure => Resource Gain
  // Resource => +Equipment
  // Equipment => +Occupation or +Soldiers or +Infrastructure
  //
  // [Harvesters]
  // N TIMBERWRIGHT + I => 500 * N * (log(I + 1) + 1) = L logs
  // N TIMBERWRIGHT + I => 500 * N * (log(I + 1) + 1) * 10 logs/plank = k planks
  //
  // N MINER + I => 300 * N * (log(I + 1) + 1) = M Metal
  // N MINER + I => 150 * N * (log(I + 1) + 1) = CP Gold/Silver/Copper Pieces
  // N MINER + I => 10 * N * (log(I + 1) + 1) = G Gems
  // N MINER + I => 1000 * N * (log(I + 1) + 1) = S Stone
  //
  // N FARMER + I => 10K * N * (log(I + 1) + 1) = w wheat bushels
  // N FARMER + I => L * (1 + (log(I + 1) + 1) / 100) = L Livestock
  // N FARMER + I => 1000 * N * (log(I + 1) + 1) = w wool/cotton/fibres
  //
  // [Secondary Materials]
  // N CHARCOLER + L-logs => L * 100 = c charcoal pieces
  //
  // [Primary Products]
  // N MILLER/BAKER + I + W-Wheat => N * W * (log(I + 1) + 1) = B bread
  //
  // N WOODCRAFTER + I + k-planks => cost of inf upgrade -= k-planks
  //
  // N ARMORER + M-Metal + I => M * 1000 GP-worth of armor = A armor
  // N WEAPONCRAFTER +/ M-Metal +/ LE-Leather +/ L-Logs +/ P-Planks + I = weapons
  //
  // N MASON + I + S-Stone => 2 * N * (log(I + 1) + 1) = B Bricks
  // N MASON + I + B-Bricks => some structure's needs
  //
  public Creature(Race r)
  {
    this.age = 0;
    this.race = r;
    this.wealth = 0;
    this.income = 0;
    this.cost_of_living = 0;
    this.occupation = generate_occupation();
  }

  public Creature(Race r, Occupation o)
  {
    this.age = 0;
    this.race = r;
    this.wealth = 0;
    this.income = 0;
    this.cost_of_living = 0;
    this.occupation = o;
    emboldOccupation(o);
  }
  // Simply set income and cost of living based on occupation
  private void emboldOccupation(Occupation o)
  {
    if (occupation_income.get(o) == null)
    {
      income = 1;
    }
    else
    {
      income = occupation_income.get(o);
    }
    cost_of_living = income * 5.0 / 6.0;
  }

  private Occupation generate_occupation()
  {
    Occupation occ;
    switch (race)
    {
      case HUMAN:
        occ = Occupation.LUMBERJACK;
        break;
      case ELF:
        occ = Occupation.LUMBERJACK;
        break;
      case DWARF:
        occ = Occupation.ARMORER;
        break;
      default:
        occ = Occupation.PEASANT;
        break;
    }
    emboldOccupation(occ);
    return occ;
  }

  public Boolean equals(Creature c)
  {
    return (c.getRace() == race) &&
          (c.getOccupation() == occupation);
  }

  public String toString()
  {
    return race.name() + " " + occupation.name() +
          " wealth,income,COL: " + wealth + " " + income + " " + cost_of_living;
  }

  public Race getRace()
  {
    return race;
  }

  public Occupation getOccupation()
  {
    return occupation;
  }

  // Per-capita wealth of this creature profile
  public double getWealth()
  {
    return wealth;
  }

  // Per-capita tax paid on the most recent tick
  public double getTax()
  {
    return last_tax_collected;
  }

  public int harvest_resource(int I)
  {
    return (int)(100.0 * Math.log(I + 1) + 1);
  }

  // Advance 'n' creatures of this profile by one tick (one week): a week of
  //  income, tax and cost of living. 'income' and 'cost_of_living' are
  //  annual, so they're converted with Sim.perTick().
  // NOTE - Births and deaths are no longer worked out here; Demographics
  //  handles them by age and sex (see Population.update).
  // Returns the number of creatures of this profile (unchanged).
  public int update(double tax_rate, int n, int inf)
  {
    // Worked for a week
    double weekly_income = Sim.perTick(income);
    last_tax_collected = weekly_income * tax_rate;
    wealth += weekly_income - last_tax_collected - Sim.perTick(cost_of_living);

    // Go into poverty
    if (wealth <= 0)
    {
      occupation = Occupation.PEASANT;
    }

    return n;
  }

  public static void main(String[] args)
  {
    Creature c = new Creature(Race.HUMAN, Occupation.LUMBERJACK);
    System.out.println(c);
    for (int i = 0; i < Sim.WEEKS_PER_YEAR; i++)
    {
      c.update(0.1, 1000, 1);
    }
    System.out.println("After one year at 10% tax: " + c);
  }
}
