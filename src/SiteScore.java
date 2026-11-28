import java.util.*;

// How good a tile is as the site of a new settlement.
//
// A settlement works the land around it, so a site is judged on the 5x5 km
// area centred on it (RADIUS 2). Each part is scored 0-1 and combined with
// the weights below into 'total' (also 0-1):
//
//  Food      (50%) - how well the area can feed people. Average of the
//                    terrain 'food_value' over the area's tiles (sea counts
//                    as 0; tiles off the edge of the map are skipped).
//                    GRASSLAND grows WHEAT, the only crop for now, so it
//                    scores highest.
//  Water     (15%) - sea/river next to the site (1.0) or within 2 tiles (0.5)
//  Materials (15%) - tiles in the area with LOGS or STONE to build with
//  Spacing   (10%) - 1.0 between MIN_SEPARATION and IDEAL_MAX_DISTANCE from
//                    the nearest settlement, falling to FAR_SPACING_SCORE at
//                    FAR_DISTANCE (too remote to trade with)
//  Safety    (10%) - the opposite of how dangerous the area's terrain is
//  Trade      (0%) - TODO: food that can be bought from nearby settlements,
//                    plus demand for what this site can produce (e.g.
//                    LUMBER from a forest). Weighted 0 until goods can move
//                    between settlements; this is what will later make
//                    forest sites worth settling.
//
// A site is INVALID (total 0) if it is sea, or if its 5x5 area overlaps an
// existing settlement's area (closer than MIN_SEPARATION tiles in x or y).
//
// An expedition sent to find a resource (e.g. STONE once home has used up
// what was lying around) scores sites with evaluate(tm, c, goal, home):
// only sites whose land can be worked for the goal (a miner on hills for
// STONE) and within Trade.TRADE_RANGE of home count, and their score is
// 0.5 + half the usual one, so any such site beats an ordinary one.
public class SiteScore implements java.io.Serializable
{
  private static final long serialVersionUID = 1L;

  // 5x5 area
  public static final int RADIUS = 2;
  // Settlements closer than this in x AND y would share land
  public static final int MIN_SEPARATION = 2 * RADIUS + 1;
  public static final double IDEAL_MAX_DISTANCE = 12.0;
  public static final double FAR_DISTANCE = 30.0;
  public static final double FAR_SPACING_SCORE = 0.3;

  public static final double FOOD_WEIGHT = 0.50;
  public static final double WATER_WEIGHT = 0.15;
  public static final double MATERIALS_WEIGHT = 0.15;
  public static final double SPACING_WEIGHT = 0.10;
  public static final double SAFETY_WEIGHT = 0.10;
  public static final double TRADE_WEIGHT = 0.0;

  // Tiles of building material in the area needed for a full materials score
  public static final int MATERIAL_TILES_NEEDED = 5;

  // How well each terrain feeds people, 0-1
  // TODO - Derive from harvest rates once LIVESTOCK, fishing etc. exist
  public static final Map<Tile.TileType, Double> food_value =
    new EnumMap<Tile.TileType, Double>(Tile.TileType.class)
    {{
      put(Tile.TileType.GRASSLAND, 1.0);
      put(Tile.TileType.HILLS, 0.35);
      put(Tile.TileType.FOREST, 0.25);
      put(Tile.TileType.MOUNTAIN, 0.05);
      put(Tile.TileType.SEA, 0.0);
    }};

  public final Coordinate site;
  public final boolean valid;
  // Why the site is invalid, or null
  public final String reason;
  public final double food;
  public final double water;
  public final double materials;
  public final double spacing;
  public final double safety;
  public final double trade;
  public final double total;
  // Closest existing settlement and its distance (null / -1 if none)
  public final Coordinate nearest_settlement;
  public final double nearest_distance;

  private SiteScore(Coordinate site, String reason, double food, double water, double materials,
                    double spacing, double safety, double trade, Coordinate nearest, double nearest_distance)
  {
    this.site = site;
    this.valid = (reason == null);
    this.reason = reason;
    this.food = food;
    this.water = water;
    this.materials = materials;
    this.spacing = spacing;
    this.safety = safety;
    this.trade = trade;
    this.nearest_settlement = nearest;
    this.nearest_distance = nearest_distance;
    this.total = !valid ? 0.0 :
      FOOD_WEIGHT * food + WATER_WEIGHT * water + MATERIALS_WEIGHT * materials +
      SPACING_WEIGHT * spacing + SAFETY_WEIGHT * safety + TRADE_WEIGHT * trade;
  }

  // As evaluate(tm, c), for an expedition looking for land that produces
  //  'goal' (null: an ordinary village) within trading range of 'home'
  public static SiteScore evaluate(TileManager tm, Coordinate c, Resource goal, Coordinate home)
  {
    SiteScore base = evaluate(tm, c);
    if (goal == null || !base.valid) return base;
    if (Project.harvesterFor(tm.getTile(c), goal) == null)
    {
      return new SiteScore(base, "Can't produce " + goal + " here", 0.0);
    }
    if (home != null && c.distance(home) > Trade.TRADE_RANGE)
    {
      return new SiteScore(base, "Too far from " + home + " to trade with it", 0.0);
    }
    return new SiteScore(base, null, 0.5 + 0.5 * base.total);
  }

  // A copy of 'base' with a different verdict and total
  private SiteScore(SiteScore base, String reason, double total)
  {
    this.site = base.site;
    this.valid = reason == null;
    this.reason = reason;
    this.food = base.food;
    this.water = base.water;
    this.materials = base.materials;
    this.spacing = base.spacing;
    this.safety = base.safety;
    this.trade = base.trade;
    this.nearest_settlement = base.nearest_settlement;
    this.nearest_distance = base.nearest_distance;
    this.total = valid ? total : 0.0;
  }

  public static SiteScore evaluate(TileManager tm, Coordinate c)
  {
    Tile center = tm.getTile(c);
    if (center == null)
    {
      return new SiteScore(c, "Off the map", 0, 0, 0, 0, 0, 0, null, -1);
    }

    // Nearest settlement
    Coordinate nearest = null;
    double nearest_distance = -1;
    boolean overlaps = false;
    for (Coordinate s : tm.getSettlements())
    {
      double d = c.distance(s);
      if (nearest == null || d < nearest_distance)
      {
        nearest = s;
        nearest_distance = d;
      }
      if (Math.max(Math.abs(c.x - s.x), Math.abs(c.y - s.y)) < MIN_SEPARATION)
      {
        overlaps = true;
      }
    }

    // Walk the 5x5 area
    // NOTE - Tiles beyond the edge of the map image are skipped rather than
    //  counted as bad land; the edge of the image isn't the edge of the world.
    double food_total = 0.0;
    double hazard_total = 0.0;
    int material_tiles = 0;
    double water = 0.0;
    int area = 0;
    for (int dx = -RADIUS; dx <= RADIUS; dx++)
    {
      for (int dy = -RADIUS; dy <= RADIUS; dy++)
      {
        Tile t = tm.getTile(c.x + dx, c.y + dy);
        if (t == null)
        {
          continue;
        }
        area++;
        Tile.TileType type = t.getTileType();
        food_total += food_value.get(type);
        hazard_total += Tile.terrain_hazard.get(type);
        if (OccupationManager.isHarvestableOn(Resource.LOGS, type) ||
            OccupationManager.isHarvestableOn(Resource.STONE, type))
        {
          material_tiles++;
        }
        if (type == Tile.TileType.SEA && !(dx == 0 && dy == 0))
        {
          int ring = Math.max(Math.abs(dx), Math.abs(dy));
          water = Math.max(water, ring == 1 ? 1.0 : 0.5);
        }
      }
    }
    double food = food_total / area;
    double materials = Math.min(1.0, material_tiles / (double)MATERIAL_TILES_NEEDED);
    double safety = 1.0 - (hazard_total / area) / Tile.max_terrain_hazard;

    double spacing = 1.0;
    if (nearest != null && nearest_distance > IDEAL_MAX_DISTANCE)
    {
      double t = Math.min(1.0, (nearest_distance - IDEAL_MAX_DISTANCE) / (FAR_DISTANCE - IDEAL_MAX_DISTANCE));
      spacing = 1.0 - t * (1.0 - FAR_SPACING_SCORE);
    }

    String reason = null;
    if (center.getTileType() == Tile.TileType.SEA)
    {
      reason = "Can't settle on water";
    }
    else if (overlaps)
    {
      reason = "Too close to the settlement at " + nearest + " (would share land)";
    }
    return new SiteScore(c, reason, food, water, materials, spacing, safety, 0.0, nearest, nearest_distance);
  }

  public String toString()
  {
    if (!valid) return site + " invalid: " + reason;
    return String.format("%s total=%.2f food=%.2f water=%.2f materials=%.2f spacing=%.2f safety=%.2f",
      site, total, food, water, materials, spacing, safety);
  }
}
