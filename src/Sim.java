import java.util.*;

// Global simulation clock and random source.
//
// TIME
//  One update/tick of the simulation is one WEEK. There are 52 weeks in a
//  year. Every rate table in the project (incomes, harvest rates, recipe
//  rates, birth/death rates, maintenance costs...) is written as an ANNUAL
//  figure so the numbers stay human readable. Use perTick() to convert an
//  annual quantity into what happens in a single tick.
//
// FOOD
//  BREAD is the only food. Each creature eats one BREAD a day, so a
//  population of N eats 7N BREAD per tick. See Population.starve() for what
//  happens when there isn't enough.
//
// RANDOMNESS
//  Every random roll in the simulation must go through Sim.rng. Seeding it
//  with Sim.setSeed() makes a run fully reproducible, which lets us replay the
//  same world with and without an event (drought, raid...) and compare.
public class Sim
{
  public enum Season
  {
    SPRING, SUMMER, AUTUMN, WINTER
  }

  public static final int WEEKS_PER_YEAR = 52;
  public static final int DAYS_PER_WEEK = 7;

  public static Random rng = new Random();
  private static long seed;
  private static long tick = 0;

  // Fixed seed for every run (GUI and tests) so results are repeatable.
  //  Change it here, or call setSeed(), to see a different world.
  public static final long DEFAULT_SEED = 1;

  static
  {
    setSeed(DEFAULT_SEED);
  }

  // Reset the random source. Call before building the world to make a run
  //  reproducible.
  public static void setSeed(long s)
  {
    seed = s;
    rng = new Random(s);
  }

  public static long getSeed()
  {
    return seed;
  }

  // Reset the clock back to week 0 of year 0
  public static void reset()
  {
    tick = 0;
  }

  // Loading a saved world: put the clock and the random source back exactly
  //  as they were, so the run continues as if it had never stopped
  public static void restore(long saved_seed, long saved_tick, Random saved_rng)
  {
    seed = saved_seed;
    tick = saved_tick;
    rng = saved_rng;
    pending_header = null;
  }

  public static void advance()
  {
    tick++;
  }

  public static long getTick()
  {
    return tick;
  }

  public static long getYear()
  {
    return tick / WEEKS_PER_YEAR;
  }

  // Week of the current year, 0-51
  public static int getWeekOfYear()
  {
    return (int)(tick % WEEKS_PER_YEAR);
  }

  // TODO - Seasons. For now it is always summer.
  public static Season getSeason()
  {
    return Season.SUMMER;
  }

  public static String getDateString()
  {
    return "Year " + getYear() + ", Week " + (getWeekOfYear() + 1);
  }

  // Convert an annual quantity into the quantity for a single tick
  public static double perTick(double annual)
  {
    return annual / WEEKS_PER_YEAR;
  }

  // Convert an annual probability (0-1) into the probability of the same
  //  event happening in a single tick, such that rolling it every tick for a
  //  year gives the original annual probability.
  public static double chancePerTick(double annual_chance)
  {
    if (annual_chance <= 0.0) return 0.0;
    if (annual_chance >= 1.0) return 1.0;
    return 1.0 - Math.pow(1.0 - annual_chance, 1.0 / WEEKS_PER_YEAR);
  }

  // Convert an annual multiplicative decay (e.g. 0.8 => 80% remains after a
  //  year) into the factor applied each tick.
  public static double decayPerTick(double annual_factor)
  {
    return Math.pow(annual_factor, 1.0 / WEEKS_PER_YEAR);
  }

  // Round a fractional quantity to an integer such that the expected value is
  //  preserved, e.g. 2.3 => 2 (70% of the time) or 3 (30% of the time).
  //  This is what lets small weekly rates (0.4 armor/week) still add up over
  //  a year instead of being truncated to 0 every tick.
  public static int roundStochastic(double value)
  {
    if (value <= 0.0) return 0;
    double floor = Math.floor(value);
    int result = (int)floor;
    if (rng.nextDouble() < value - floor)
    {
      result += 1;
    }
    return result;
  }

  public static boolean roll(double chance)
  {
    return rng.nextDouble() < chance;
  }

  // ---------------------------------------------------------------------
  // Week headers in the console: "---- Year 0, Week 5 ----" is only printed
  //  if something else gets printed that week (see HeaderedStream)
  // ---------------------------------------------------------------------
  private static volatile String pending_header = null;

  // The header to print before the next line of output, if any comes
  public static void setWeekHeader(String header)
  {
    pending_header = header;
  }

  // An output stream that writes the pending week header (once) before the
  //  first thing written to it after the header was set
  public static class HeaderedStream extends java.io.OutputStream
  {
    private final java.io.OutputStream out;

    public HeaderedStream(java.io.OutputStream out)
    {
      this.out = out;
    }

    private void header() throws java.io.IOException
    {
      String h = pending_header;
      if (h != null)
      {
        pending_header = null;
        out.write((h + System.lineSeparator()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
      }
    }

    @Override
    public void write(int c) throws java.io.IOException
    {
      header();
      out.write(c);
    }

    @Override
    public void write(byte[] buf, int off, int len) throws java.io.IOException
    {
      if (len <= 0) return;
      header();
      out.write(buf, off, len);
    }

    @Override
    public void flush() throws java.io.IOException
    {
      out.flush();
    }
  }
}
