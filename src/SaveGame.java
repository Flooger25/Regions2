import java.io.*;
import java.util.*;

// Saving and loading a whole world: every tile, settlement, project,
//  expedition and trade shipment (the TileManager and everything it holds),
//  plus the clock and the random source. Loading a save and running on
//  gives exactly the same results as if the run had never stopped.
//
// Saves are Java-serialized files (.pulchra), kept in saves/ by default.
// NOTE - A save made by an older version of the code still loads as long
//  as fields were only added (new ones start at their defaults); renaming
//  or removing fields, or changing their types, can make old saves
//  unreadable.
public class SaveGame
{
  public static final String FOLDER = "saves";
  public static final String EXTENSION = ".pulchra";
  // Bumped when saves from older versions can no longer be read
  public static final int VERSION = 1;

  // What goes in the file
  public static class Data implements Serializable
  {
    private static final long serialVersionUID = 1L;
    public int version;
    // The map image the world was built from, and its size in tiles
    public String map_path;
    public int width;
    public int height;
    public long seed;
    public long tick;
    public Random rng;
    public TileManager world;
    public Date saved_at;
  }

  // Write 'world' (built from 'map_path', 'width' x 'height' tiles) to 'file'
  public static void save(TileManager world, String map_path, int width, int height, File file) throws IOException
  {
    Data d = new Data();
    d.version = VERSION;
    d.map_path = map_path;
    d.width = width;
    d.height = height;
    d.seed = Sim.getSeed();
    d.tick = Sim.getTick();
    d.rng = Sim.rng;
    d.world = world;
    d.saved_at = new Date();
    File dir = file.getAbsoluteFile().getParentFile();
    if (dir != null) dir.mkdirs();
    try (ObjectOutputStream out = new ObjectOutputStream(new BufferedOutputStream(new FileOutputStream(file))))
    {
      out.writeObject(d);
    }
  }

  // Read a save from 'file'. The world isn't used until restore() is called.
  public static Data read(File file) throws IOException, ClassNotFoundException
  {
    try (ObjectInputStream in = new ObjectInputStream(new BufferedInputStream(new FileInputStream(file))))
    {
      Object o = in.readObject();
      if (!(o instanceof Data))
      {
        throw new IOException(file + " isn't a Pulchra save");
      }
      Data d = (Data)o;
      if (d.version != VERSION)
      {
        throw new IOException(file + " is a version " + d.version + " save; this version reads " + VERSION);
      }
      return d;
    }
  }

  // Make 'd' the running world: the clock, the random source, and anything
  //  else that points at the world (States). Returns the world.
  public static TileManager restore(Data d)
  {
    Sim.restore(d.seed, d.tick, d.rng);
    State.manager = d.world;
    return d.world;
  }

  // A default file name for a save of the current date, e.g.
  //  saves/year12_week30.pulchra
  public static File defaultFile()
  {
    return new File(FOLDER, String.format("year%d_week%d%s", Sim.getYear(), Sim.getWeekOfYear() + 1, EXTENSION));
  }
}
