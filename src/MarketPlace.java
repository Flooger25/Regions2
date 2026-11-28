import java.util.*;

// Somewhere a Market runs: a single Tile (tests, or a tile on its own) or a
//  whole Settlement. It holds the goods and the people.
public interface MarketPlace
{
  // Goods there
  int getResourceQuantity(Resource r);
  int extractResource(Resource r, int quantity);
  // What the village keeps of 'r' for upkeep and building (not for sale)
  int keepForUpkeep(Resource r);
  // What there is of 'r' beyond that
  int unreserved(Resource r);
  // People in each job group, children shared out among them
  Map<Occupation, Double> members();
  // Adults working as 'o'
  int countOf(Occupation o);
}
