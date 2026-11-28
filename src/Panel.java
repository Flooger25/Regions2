import java.awt.*;
import javax.swing.*;
import java.awt.event.*;
import java.lang.*;
import java.util.*;

// Main window. Layout follows gui_design.bmp:
//
//  +-----------------------------------------------------+
//  | View: [dropdown]  Year/Week  [Update]  Run controls  |
//  | Event: [dropdown] [Run on selected tile]             |
//  +---------------------------------------+-------------+
//  |                                       | Tile        |
//  |                 MAP                   | details     |
//  |                                       |             |
//  +---------------------------------------+-------------+
//  | Event log                                           |
//  +-----------------------------------------------------+
//
// Click a tile to select it. The details panel shows information about the
// selected tile that matches the current view (Geography, State, ...).
// The window and the dividers between the map, details and log can be
// resized; the map's tiles grow or shrink to fit.
// Everything printed is also saved to a time-stamped file in logs/.
public class Panel extends JPanel implements ActionListener
{
  // Map types for different ways to visualize
  public enum MapType
  {
    DEFAULT, STATE, GEOGRAPHIC, POPULATION, SITE, SETTLEMENT, TRADE, ROADS, WEATHER
  }
  // Button event types
  public enum ButtonType
  {
    NEXT, KINGDOM, CITYSTATE, REGION
  }
  // Initialization of the primary variables
  public static final Random rand = new Random();
  public static final int button_height = 50;
  // Width of the tile details panel on the right
  public static final int info_width = 330;

  // Map image used when none is given. Map images live in bin/maps/. Paths
  //  are relative to the Regions2 folder, so launch with run.bat from there.
  public static final String default_map = "bin/maps/ismaia_base_50x25.png";
  // Largest size the map area is allowed to take on screen, in pixels. The
  //  tile size ('scale') is picked so the whole map fits inside this.
  public static final int max_map_width = 1000;
  public static final int max_map_height = 700;

  // Map size in tiles, read from the map image (1 pixel = 1 tile)
  // The map image this world was built from (saved with the world)
  private final String map_path;
  public final int width;
  public final int height;
  // Starting size of one tile on screen, in pixels. The map is redrawn to
  //  fit the window, see tileSize().
  public final int scale;

  private MapType map = MapType.DEFAULT;
  // Tile selected by clicking on the map, null if none
  private Coordinate selected = null;
  // Trade view: a route (seller, buyer) or a cart clicked on the map
  private Coordinate[] picked_route = null;
  private Trade.Shipment picked_cart = null;

  public TileManager tm;
  public JFrame frame;
  public JPanel panel;
  public JButton button2;

  private MapCanvas canvas;
  private JEditorPane info;
  private JLabel date_label;
  private JComboBox<String> event_box;
  private JTextArea log_area;
  // Number of event log lines already shown
  private int log_lines_shown = 0;

  // Running automatically: a timer advances the simulation a week at a
  //  time. 'weeks_remaining' counts down for "Run N weeks"; -1 means run
  //  until stopped.
  private javax.swing.Timer run_timer;
  private int weeks_remaining = -1;
  private JButton start_button;
  private JSpinner run_weeks_spinner;
  private JComboBox<String> speed_box;
  // Run speeds and the delay between weeks for each, in milliseconds
  public static final String[] speed_names = { "1 week/sec", "2 weeks/sec", "5 weeks/sec", "10 weeks/sec", "Fastest" };
  public static final int[] speed_delays = { 1000, 500, 200, 100, 1 };

  // Events that can be run on the selected tile
  public static final String EVENT_ORDER = "Order expedition";
  public static final String EVENT_LAUNCH = "Launch ready expedition";
  public static final String EVENT_CANCEL = "Cancel projects here";
  public static final String EVENT_BUILD = "Toggle building up here";
  public static final String[] event_types = { EVENT_ORDER, EVENT_LAUNCH, EVENT_CANCEL, EVENT_BUILD };

  public Panel()
  {
    this(default_map);
  }

  // Build the world from the map image at 'map_path'. The map is as many
  //  tiles wide and tall as the image is pixels.
  public Panel(String map_path)
  {
    java.io.File file = new java.io.File(map_path);
    java.awt.image.BufferedImage img = null;
    try
    {
      img = javax.imageio.ImageIO.read(file);
    }
    catch (java.io.IOException e)
    {
      // Reported below
    }
    if (img == null)
    {
      throw new IllegalArgumentException("Could not read map image: " + file.getAbsolutePath()
        + " (paths are relative to the folder you launch from; run run.bat from the Regions2 folder)");
    }
    this.width = img.getWidth();
    this.height = img.getHeight();
    this.scale = Math.max(1, Math.min(max_map_width / width, max_map_height / height));
    System.out.println("Map " + map_path + " : " + width + " x " + height + " tiles, " + scale + " px per tile");
    this.map_path = map_path;
    this.tm = new TileManager(width, height, map_path);
  }

  // Map views, in the order their buttons are shown
  private static final String[] VIEW_NAMES = {
    "Default", "Geography", "Settlements", "State", "Trade", "Roads", "Population Density", "Settlement Score" };
  private static final MapType[] VIEW_TYPES = {
    MapType.DEFAULT, MapType.GEOGRAPHIC, MapType.SETTLEMENT, MapType.STATE, MapType.TRADE, MapType.ROADS, MapType.POPULATION, MapType.SITE };

  public JPanel buildUI()
  {
    frame = new JFrame("Pulchra");
    panel = new JPanel(new BorderLayout(8, 8));
    panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

    // [Top] Toolbar: the date, stepping and running, saving and loading
    JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
    JPanel toolbars = new JPanel(new GridLayout(1, 1));
    toolbars.add(toolbar);

    // [Left] Side bar: a button for every map view, then events
    JPanel side = new JPanel();
    side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
    JPanel views = new JPanel(new GridLayout(0, 1, 0, 4));
    views.setBorder(BorderFactory.createCompoundBorder(
      BorderFactory.createTitledBorder(BorderFactory.createLineBorder(Color.BLACK, 2), "Map view"),
      BorderFactory.createEmptyBorder(4, 6, 6, 6)));
    ButtonGroup view_group = new ButtonGroup();
    for (int i = 0; i < VIEW_NAMES.length; i++)
    {
      final String name = VIEW_NAMES[i];
      final MapType type = VIEW_TYPES[i];
      JToggleButton b = new JToggleButton(name, type == map);
      b.setFocusPainted(false);
      b.addActionListener(e -> {
        if (map == type) return;
        map = type;
        guiLog("View changed to " + name);
        printMap();
      });
      view_group.add(b);
      views.add(b);
    }
    views.setAlignmentX(Component.LEFT_ALIGNMENT);
    views.setMaximumSize(new Dimension(Integer.MAX_VALUE, views.getPreferredSize().height));
    side.add(views);
    side.add(Box.createVerticalStrut(8));
    JButton button = new JButton("Update");
    button.addActionListener(this);
    date_label = new JLabel();
    toolbar.add(date_label);
    toolbar.add(Box.createHorizontalStrut(12));
    toolbar.add(button);
    // Running automatically
    toolbar.add(Box.createHorizontalStrut(12));
    start_button = new JButton("Start");
    start_button.addActionListener(e -> {
      if (run_timer.isRunning())
      {
        guiLog("Stop pressed (" + Sim.getDateString() + ")");
        stopRunning();
      }
      else
      {
        guiLog("Start pressed: running until stopped at " + speed_box.getSelectedItem());
        startRunning(-1);
      }
    });
    toolbar.add(start_button);
    // Up to 100,000 weeks (nearly 2,000 years) in one go
    run_weeks_spinner = new JSpinner(new SpinnerNumberModel(10, 1, 100000, 1));
    JButton run_weeks = new JButton("Run weeks");
    run_weeks.addActionListener(e -> {
      int n = (Integer)run_weeks_spinner.getValue();
      guiLog("Run " + n + " weeks pressed at " + speed_box.getSelectedItem());
      startRunning(n);
    });
    toolbar.add(run_weeks_spinner);
    toolbar.add(run_weeks);
    speed_box = new JComboBox<String>(speed_names);
    speed_box.setSelectedIndex(1);
    speed_box.addActionListener(e -> {
      guiLog("Speed changed to " + speed_box.getSelectedItem());
      run_timer.setDelay(speed_delays[speed_box.getSelectedIndex()]);
    });
    toolbar.add(new JLabel("Speed:"));
    toolbar.add(speed_box);
    // Saving and loading the whole world (see SaveGame)
    toolbar.add(Box.createHorizontalStrut(12));
    JButton save_button = new JButton("Save world");
    save_button.addActionListener(e -> saveWorld());
    toolbar.add(save_button);
    JButton load_button = new JButton("Load world");
    load_button.addActionListener(e -> loadWorld());
    toolbar.add(load_button);
    run_timer = new javax.swing.Timer(speed_delays[1], e -> runOneWeek());
    // Events: pick one, select a tile on the map, then run it there
    JPanel events = new JPanel(new GridLayout(0, 1, 0, 4));
    events.setBorder(BorderFactory.createCompoundBorder(
      BorderFactory.createTitledBorder(BorderFactory.createLineBorder(Color.BLACK, 2), "Event"),
      BorderFactory.createEmptyBorder(4, 6, 6, 6)));
    event_box = new JComboBox<String>(event_types);
    events.add(event_box);
    JButton run_event = new JButton("Run on selected tile");
    run_event.addActionListener(e -> runEvent());
    events.add(run_event);
    events.setAlignmentX(Component.LEFT_ALIGNMENT);
    events.setMaximumSize(new Dimension(Integer.MAX_VALUE, events.getPreferredSize().height));
    side.add(events);
    side.add(Box.createVerticalGlue());
    panel.add(toolbars, BorderLayout.NORTH);
    panel.add(side, BorderLayout.WEST);

    // [Left] Map
    canvas = new MapCanvas();
    canvas.setPreferredSize(new Dimension(width * scale, height * scale));
    canvas.addMouseListener(new PanelListener());
    // Keep the map usable when the window is small or the dividers are moved
    canvas.setMinimumSize(new Dimension(Math.max(200, width * 4), Math.max(120, height * 4)));
    JPanel map_frame = new JPanel(new BorderLayout());
    map_frame.setBorder(BorderFactory.createLineBorder(Color.BLACK, 2));
    map_frame.add(canvas, BorderLayout.CENTER);

    // [Right] Tile details
    info = new JEditorPane("text/html", "");
    info.setEditable(false);
    info.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
    info.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    JScrollPane info_scroll = new JScrollPane(info);
    info_scroll.setPreferredSize(new Dimension(info_width, Math.max(400, height * scale)));
    info_scroll.setBorder(BorderFactory.createTitledBorder(
      BorderFactory.createLineBorder(Color.BLACK, 2), "Tile details"));
    info_scroll.setMinimumSize(new Dimension(150, 100));

    // [Bottom] Event log
    log_area = new JTextArea(6, 40);
    log_area.setEditable(false);
    log_area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    JScrollPane log_scroll = new JScrollPane(log_area);
    log_scroll.setBorder(BorderFactory.createTitledBorder(
      BorderFactory.createLineBorder(Color.BLACK, 2), "Event log"));
    log_scroll.setMinimumSize(new Dimension(100, 60));

    // Draggable dividers: map | details, and (map + details) / log.
    //  Extra space goes to the map.
    JSplitPane map_and_info = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, map_frame, info_scroll);
    map_and_info.setResizeWeight(1.0);
    map_and_info.setContinuousLayout(true);
    JSplitPane main_and_log = new JSplitPane(JSplitPane.VERTICAL_SPLIT, map_and_info, log_scroll);
    main_and_log.setResizeWeight(1.0);
    main_and_log.setContinuousLayout(true);
    panel.add(main_and_log, BorderLayout.CENTER);

    frame.setContentPane(panel);
    frame.setResizable(true);
    frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
    frame.pack();
    frame.setVisible(true);

    printMap();
    return panel;
  }

  public JFrame getFrame()
  {
    return frame;
  }

  public void update()
  {
    tm.update();
  }

  public Coordinate[][] getMap()
  {
    return tm.getMap();
  }

  // Size of one tile on screen right now: as big as fits the map area
  public int tileSize()
  {
    if (canvas == null || canvas.getWidth() <= 0 || canvas.getHeight() <= 0)
    {
      return scale;
    }
    return Math.max(1, Math.min(canvas.getWidth() / width, canvas.getHeight() / height));
  }

  // Redraw the map and refresh the date and tile details
  public void printMap()
  {
    if (!SwingUtilities.isEventDispatchThread())
    {
      SwingUtilities.invokeLater(() -> printMap());
      return;
    }
    if (canvas == null)
    {
      return;
    }
    date_label.setText(Sim.getDateString());
    canvas.repaint();
    refreshInfo();
    refreshLog();
  }

  // Color of a tile in the current map view
  private Color getTileViewColor(int x, int y, int max_population)
  {
    Coordinate c = getMap()[x][y];
    Tile tile = tm.getTile(c);
    switch (map)
    {
      case GEOGRAPHIC:
        return tile.getTileColor();
      case STATE:
        return stateColor(tile, tm.getState(c));
      // Set color based on current population over max population found
      case POPULATION:
        if (max_population > 0)
        {
          float ratio = Math.min(1.0f, tile.getPopulation().getPopulation() / (float)max_population);
          return new Color(1.0f, 1.0f - ratio, 1.0f - ratio);
        }
        return Color.WHITE;
      case SITE:
        return siteColor(SiteScore.evaluate(tm, c));
      case SETTLEMENT:
        return settlementColor(tile);
      case TRADE:
        return tradeColor(tile);
      case ROADS:
        return roadColor(tile);
      default:
        // The color from the source map image
        if (tile.getColor() != null)
        {
          return tile.getColor();
        }
        return tile.getTileColor();
    }
  }

  // Draws the map. Swing calls paintComponent whenever the map needs to be
  //  redrawn, so the map no longer disappears when the window is covered.
  private class MapCanvas extends JPanel
  {
    @Override
    protected void paintComponent(Graphics graphics)
    {
      super.paintComponent(graphics);
      Graphics2D g = (Graphics2D)graphics;
      int scale = tileSize();
      // Find the current max population when drawing. TileManager.max_population
      //  is measured mid-update, before migrants arrive, so a tile can exceed it.
      int max_population = 0;
      for (int x = 0; x < width; x++)
      {
        for (int y = 0; y < height; y++)
        {
          max_population = Math.max(max_population, tm.getTile(x, y).getPopulation().getPopulation());
        }
      }
      for (int x = 0; x < width; x++)
      {
        for (int y = 0; y < height; y++)
        {
          g.setColor(getTileViewColor(x, y, max_population));
          g.fillRect(x * scale, y * scale, scale, scale);
          // Faint grid so neighboring tiles of the same color can be told
          //  apart. Skipped when tiles are too small for it to help.
          if (scale >= 8)
          {
            g.setColor(new Color(0, 0, 0, 40));
            g.drawRect(x * scale, y * scale, scale - 1, scale - 1);
          }
        }
      }
      drawMarkers(g);
      if (map == MapType.SETTLEMENT) drawSettlementNames(g);
      if (map == MapType.STATE) drawStates(g);
      if (map == MapType.TRADE) drawTrade(g);
      // Outline the selected tile. Small tiles get the outline drawn around
      //  them instead of inside, so it stays visible.
      if (selected != null)
      {
        int inset = scale >= 16 ? 2 : -3;
        int sx = selected.x * scale + inset;
        int sy = selected.y * scale + inset;
        int size = scale - 2 * inset;
        Stroke old = g.getStroke();
        g.setStroke(new BasicStroke(4));
        g.setColor(Color.BLACK);
        g.drawRect(sx, sy, size, size);
        g.setStroke(new BasicStroke(2));
        g.setColor(Color.YELLOW);
        g.drawRect(sx, sy, size, size);
        g.setStroke(old);
      }
    }
  }

  // Settlements (white square, black border) and expeditions (orange dot
  //  with the trail they walked) on top of every map view
  private void drawMarkers(Graphics2D g)
  {
    Object old_aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    Stroke old_stroke = g.getStroke();
    int scale = tileSize();
    int half = scale / 2;

    int house = Math.max(5, scale / 3);
    for (Coordinate s : tm.getSettlements())
    {
      int cx = s.x * scale + half;
      int cy = s.y * scale + half;
      g.setColor(Color.WHITE);
      g.fillRect(cx - house / 2, cy - house / 2, house, house);
      g.setColor(Color.BLACK);
      g.setStroke(new BasicStroke(2));
      g.drawRect(cx - house / 2, cy - house / 2, house, house);
    }

    Color trail_color = new Color(230, 120, 0, 170);
    int dot = Math.max(6, scale / 2);
    for (Expedition e : tm.getExpeditions())
    {
      if (!e.isActive()) continue;
      ArrayList<Coordinate> trail = e.getTrail();
      g.setColor(trail_color);
      g.setStroke(new BasicStroke(Math.max(2, scale / 8), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      for (int i = 1; i < trail.size(); i++)
      {
        Coordinate a = trail.get(i - 1);
        Coordinate b = trail.get(i);
        g.drawLine(a.x * scale + half, a.y * scale + half, b.x * scale + half, b.y * scale + half);
      }
      Coordinate p = e.getPosition();
      g.setColor(new Color(240, 130, 0));
      g.fillOval(p.x * scale + half - dot / 2, p.y * scale + half - dot / 2, dot, dot);
      g.setColor(Color.BLACK);
      g.setStroke(new BasicStroke(1.5f));
      g.drawOval(p.x * scale + half - dot / 2, p.y * scale + half - dot / 2, dot, dot);
    }
    g.setStroke(old_stroke);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, old_aa);
  }

  // Settlements view: each settlement in its own colour (the same every
  //  time, from its id), its more built-up tiles darker; other land faded
  private static Color settlementColor(Tile tile)
  {
    Settlement g = tile.getSettlement();
    if (g == null)
    {
      Color base = tile.getTileColor();
      return new Color((base.getRed() + 3 * 235) / 4, (base.getGreen() + 3 * 235) / 4, (base.getBlue() + 3 * 235) / 4);
    }
    float hue = (float)((g.getId() * 0.618033988749895 + 0.05) % 1.0);
    float brightness = Math.max(0.4f, 0.92f - 0.1f * tile.getInfrastructureLevel());
    return Color.getHSBColor(hue, 0.8f, brightness);
  }

  // State view: a state's tiles in its colour, darker where more built up,
  //  settled tiles stronger than its claims; land nobody rules faded
  private static Color stateColor(Tile tile, State st)
  {
    if (st == null)
    {
      Color base = tile.getTileColor();
      return new Color((base.getRed() + 3 * 235) / 4, (base.getGreen() + 3 * 235) / 4, (base.getBlue() + 3 * 235) / 4);
    }
    float[] hsb = Color.RGBtoHSB(st.getColor().getRed(), st.getColor().getGreen(), st.getColor().getBlue(), null);
    if (tile.getSettlement() == null)
    {
      // Land it rules that nobody has settled
      return Color.getHSBColor(hsb[0], 0.28f, 0.97f);
    }
    float brightness = Math.max(0.4f, 0.92f - 0.1f * tile.getInfrastructureLevel());
    return Color.getHSBColor(hsb[0], 0.75f, brightness);
  }

  // State view: outlines (thick between states, thin between a state's
  //  settlements), each state's name by its capital, its settlements' names
  //  smaller
  private void drawStates(Graphics2D g)
  {
    int scale = tileSize();
    Object old_aa = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    Stroke old_stroke = g.getStroke();
    int[][] sides = { { 0, -1 }, { 0, 1 }, { -1, 0 }, { 1, 0 } };
    // Each state's border: wherever its land meets land it doesn't rule
    g.setStroke(new BasicStroke(3));
    g.setColor(new Color(20, 20, 20));
    for (int x = 0; x < tm.getWidth(); x++)
    {
      for (int y = 0; y < tm.getHeight(); y++)
      {
        State st = tm.getState(tm.getCoordinate(x, y));
        if (st == null) continue;
        for (int[] d : sides)
        {
          if (tm.getState(tm.getCoordinate(x + d[0], y + d[1])) != st) drawEdge(g, x, y, d, scale);
        }
      }
    }
    // Its settlements inside it, thinner
    g.setStroke(new BasicStroke(1.5f));
    g.setColor(new Color(40, 40, 40, 200));
    for (Settlement s : tm.getSettlementGroups())
    {
      for (Tile t : s.getTiles())
      {
        Coordinate c = t.getCoordinate();
        for (int[] d : sides)
        {
          Coordinate n = tm.getCoordinate(c.x + d[0], c.y + d[1]);
          if (tm.settlementOf(n) != s && tm.getState(n) == s.getState()) drawEdge(g, c.x, c.y, d, scale);
        }
      }
    }
    g.setStroke(old_stroke);
    int map_width = tm.getWidth() * scale;
    Font small = new Font("SansSerif", Font.PLAIN, Math.max(10, Math.min(12, scale - 6)));
    Font big = new Font("SansSerif", Font.BOLD, Math.max(12, Math.min(16, scale - 2)));
    for (Settlement s : tm.getSettlementGroups())
    {
      boolean capital = s.getState() != null && s.getState().getCapital() == s;
      String label = capital ? s.getState().getName() : s.getName();
      g.setFont(capital ? big : small);
      FontMetrics fm = g.getFontMetrics();
      int w = fm.stringWidth(label);
      int x = Math.max(3, Math.min(map_width - w - 3, s.getSeat().x * scale + scale / 2 - w / 2));
      int y = s.getSeat().y * scale - 4;
      if (y - fm.getAscent() < 0) y = s.getSeat().y * scale + scale + fm.getAscent() + 2;
      g.setColor(capital ? new Color(255, 255, 255, 230) : new Color(255, 255, 255, 190));
      g.fillRoundRect(x - 3, y - fm.getAscent(), w + 6, fm.getAscent() + fm.getDescent(), 6, 6);
      g.setColor(Color.BLACK);
      g.drawString(label, x, y);
    }
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, old_aa);
  }

  // Roads view: land darker brown the more it's been travelled (road use
  //  counted on a log scale: 10, 100, 1,000, ... each a step darker); sea
  //  and untravelled land faded
  private static Color roadColor(Tile tile)
  {
    Color base = tile.getTileColor();
    Color faded = new Color((base.getRed() + 4 * 240) / 5, (base.getGreen() + 4 * 240) / 5, (base.getBlue() + 4 * 240) / 5);
    if (tile.getTileType() == Tile.TileType.SEA) return faded;
    double k = Math.max(0.0, Math.min(1.0, Math.log10(Math.max(1.0, tile.getRoadUse())) / 5.0));
    if (k <= 0.0) return faded;
    Color road = new Color(110, 60, 20);
    return new Color((int)(faded.getRed() + (road.getRed() - faded.getRed()) * k),
                     (int)(faded.getGreen() + (road.getGreen() - faded.getGreen()) * k),
                     (int)(faded.getBlue() + (road.getBlue() - faded.getBlue()) * k));
  }

  // ROADS view: how worn the land here is, how fast it's crossed, and which
  //  trade routes go through it
  private void appendRoads(StringBuilder sb, Tile tile)
  {
    sb.append("<table>");
    if (tile.getTileType() == Tile.TileType.SEA)
    {
      row(sb, "Road", "Sea: no roads");
      sb.append("</table>");
      return;
    }
    double now = tile.getTravelTime();
    double unworn = Tile.travelTime(tile.getTileType(), 1.0, tile.getInfrastructureLevel());
    row(sb, "Road use", String.format("%,.0f", tile.getRoadUse()));
    row(sb, "Crossing it", String.format("%.0f minutes (%.0f unworn, %.0f%% quicker)", now, unworn,
      Math.max(0.0, (1.0 - now / unworn) * 100)));
    row(sb, "Danger", String.format("%.2f%% chance of death crossing it", tm.getHazard(selected) * 100));
    row(sb, "Wear fades", String.format("to %.0f%% each year unless it's used", Tile.road_decay_per_year * 100));
    sb.append("</table>");
    // Trade routes through here (last 52 weeks)
    Map<String, Double> through = new TreeMap<String, Double>();
    for (Trade.Sale sale : tm.getTrade().getHistory())
    {
      if (!pathOf(sale.from, sale.to).contains(selected)) continue;
      through.merge(partnerName(sale.from) + " to " + partnerName(sale.to), sale.value(), Double::sum);
    }
    sb.append("<h3>Trade routes through here (last 52 weeks)</h3>");
    if (through.isEmpty())
    {
      sb.append("<p>None</p>");
      return;
    }
    sb.append("<table>");
    for (Map.Entry<String, Double> e : through.entrySet()) row(sb, e.getKey(), String.format("%,.0f bread worth", e.getValue()));
    sb.append("</table>");
  }

  // Trade view: a settled tile green if its land grows more food than its
  //  people eat (it feeds the rest of its settlement), orange if less (it's
  //  fed by them), stronger the bigger the difference; other land faded
  private static final Color FEEDS = new Color(46, 125, 50);
  private static final Color FED = new Color(230, 120, 20);
  private static Color tradeColor(Tile tile)
  {
    Color base = tile.getTileColor();
    Color faded = new Color((base.getRed() + 4 * 240) / 5, (base.getGreen() + 4 * 240) / 5, (base.getBlue() + 4 * 240) / 5);
    if (tile.getSettlement() == null) return faded;
    double grown = tile.getFoodGrown(), eaten = tile.getFoodEaten();
    if (grown + eaten < 1.0) return new Color(225, 225, 225);
    // log2 of the ratio, so 2x as much and half as much look alike
    double r = Math.log((grown + 1.0) / (eaten + 1.0)) / Math.log(2.0);
    double k = Math.min(1.0, Math.abs(r) / 2.0);
    Color to = r >= 0 ? FEEDS : FED;
    int w = 245;
    return new Color((int)(w + (to.getRed() - w) * (0.25 + 0.75 * k)), (int)(w + (to.getGreen() - w) * (0.25 + 0.75 * k)),
                     (int)(w + (to.getBlue() - w) * (0.25 + 0.75 * k)));
  }

  // Trade routes in the last year, as { from, to } -> value in BREAD
  private Map<String, double[]> tradeRoutes()
  {
    Map<String, double[]> routes = new LinkedHashMap<String, double[]>();
    for (Trade.Sale sale : tm.getTrade().getHistory())
    {
      String key = sale.from.x + "," + sale.from.y + ">" + sale.to.x + "," + sale.to.y;
      routes.computeIfAbsent(key, k -> new double[] { sale.from.x, sale.from.y, sale.to.x, sale.to.y, 0.0 })[4] += sale.value();
    }
    return routes;
  }

  private static final Color DOMESTIC = new Color(25, 90, 200);
  private static final Color FOREIGN = new Color(200, 30, 45);
  private static final Color STATELESS = new Color(90, 90, 90);

  // Trade view: state borders, settlement outlines, a line for each trade
  //  route between settlements in the last year (thicker for more, arrow
  //  towards the buyer; blue within a state, red between states), carts on
  //  the road, and a legend
  private void drawTrade(Graphics2D g)
  {
    int scale = tileSize();
    Object old_aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    Stroke old_stroke = g.getStroke();
    int[][] sides = { { 0, -1 }, { 0, 1 }, { -1, 0 }, { 1, 0 } };
    // State borders, dashed
    g.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] { 5f, 4f }, 0f));
    g.setColor(new Color(60, 60, 60, 170));
    for (int x = 0; x < tm.getWidth(); x++)
    {
      for (int y = 0; y < tm.getHeight(); y++)
      {
        State st = tm.getState(tm.getCoordinate(x, y));
        if (st == null) continue;
        for (int[] d : sides)
        {
          if (tm.getState(tm.getCoordinate(x + d[0], y + d[1])) != st) drawEdge(g, x, y, d, scale);
        }
      }
    }
    // Settlement outlines
    g.setStroke(new BasicStroke(1.5f));
    g.setColor(new Color(30, 30, 30));
    for (Settlement st : tm.getSettlementGroups())
    {
      for (Tile t : st.getTiles())
      {
        Coordinate c = t.getCoordinate();
        for (int[] d : sides)
        {
          if (tm.settlementOf(tm.getCoordinate(c.x + d[0], c.y + d[1])) != st) drawEdge(g, c.x, c.y, d, scale);
        }
      }
    }
    // Routes
    Map<String, double[]> routes = tradeRoutes();
    double most = 1.0;
    for (double[] r : routes.values()) most = Math.max(most, r[4]);
    for (double[] r : routes.values())
    {
      Coordinate from = tm.getCoordinate((int)r[0], (int)r[1]);
      Coordinate to = tm.getCoordinate((int)r[2], (int)r[3]);
      State a = tm.getState(from), b = tm.getState(to);
      Color color = a == null || b == null ? STATELESS : a == b ? DOMESTIC : FOREIGN;
      float width = routeWidth(r[4], most);
      boolean picked = picked_route != null && picked_route[0] == from && picked_route[1] == to;
      double[][] line = routeLine(pathOf(from, to), scale);
      if (picked)
      {
        // A dark halo around the picked route
        g.setColor(new Color(0, 0, 0, 200));
        g.setStroke(new BasicStroke(width + 5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(polyline(line, line.length));
      }
      drawRoute(g, line, width, color);
    }
    // Carts on the road: a dot part way along, by how far they've come
    for (Trade.Shipment sh : tm.getTrade().getInTransit())
    {
      double[] c = cartPoint(sh, scale);
      int cx = (int)c[0], cy = (int)c[1];
      int dot = cartSize(scale);
      if (sh == picked_cart)
      {
        // A ring around the picked cart
        dot += 6;
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(3f));
        g.drawOval(cx - dot / 2 - 3, cy - dot / 2 - 3, dot + 6, dot + 6);
      }
      g.setColor(new Color(255, 210, 60));
      g.fillOval(cx - dot / 2, cy - dot / 2, dot, dot);
      g.setColor(Color.BLACK);
      g.setStroke(new BasicStroke(1f));
      g.drawOval(cx - dot / 2, cy - dot / 2, dot, dot);
    }
    // Settlement names
    g.setFont(new Font("SansSerif", Font.PLAIN, Math.max(10, Math.min(12, scale - 6))));
    FontMetrics fm = g.getFontMetrics();
    int map_width = tm.getWidth() * scale;
    for (Settlement st : tm.getSettlementGroups())
    {
      String label = st.getName();
      int w = fm.stringWidth(label);
      int x = Math.max(3, Math.min(map_width - w - 3, st.getSeat().x * scale + scale / 2 - w / 2));
      int y = st.getSeat().y * scale - 4;
      if (y - fm.getAscent() < 0) y = st.getSeat().y * scale + scale + fm.getAscent() + 2;
      g.setColor(new Color(255, 255, 255, 200));
      g.fillRoundRect(x - 3, y - fm.getAscent(), w + 6, fm.getAscent() + fm.getDescent(), 6, 6);
      g.setColor(Color.BLACK);
      g.drawString(label, x, y);
    }
    drawTradeLegend(g, scale);
    g.setStroke(old_stroke);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, old_aa);
  }

  // How thick a route worth 'value' is drawn, 'most' being the busiest
  private static float routeWidth(double value, double most)
  {
    return (float)(1.5 + 7.0 * Math.sqrt(value / Math.max(1.0, most)));
  }

  // The tiles a route from 'a' to 'b' goes through now (see Trade.route)
  private java.util.List<Coordinate> pathOf(Coordinate a, Coordinate b)
  {
    return tm.getTrade().route(tm, a, b).path;
  }

  // The tiles a cart goes through (carts from before roads go straight)
  private static java.util.List<Coordinate> pathOf(Trade.Shipment sh)
  {
    return sh.path != null ? sh.path : Arrays.asList(sh.from, sh.to);
  }

  // Weeks a cart's trip takes, and the week it set out
  private static long[] tripOf(Trade.Shipment sh)
  {
    long weeks = sh.set_out >= 0 ? Math.max(1, sh.arrives - sh.set_out)
                                 : Math.max(1, (long)Math.ceil(sh.from.distance(sh.to) / Trade.TRAVEL_TILES_PER_WEEK));
    return new long[] { weeks, sh.arrives - weeks };
  }

  // Where a cart is drawn: part way along its path, by how far it's come
  //  (half way through each week it's on the road)
  private static double[] cartPoint(Trade.Shipment sh, int scale)
  {
    long[] trip = tripOf(sh);
    double done = Math.max(0.0, Math.min(1.0, (Sim.getTick() - trip[1] + 0.5) / trip[0]));
    return along(routeLine(pathOf(sh), scale), done);
  }

  // The line drawn for a path, in pixels: through its tiles' centres, a
  //  little to the right of the way it goes (so the two directions of a
  //  route sit side by side), and pulled in off the settlements at its ends
  private static double[][] routeLine(java.util.List<Coordinate> path, int scale)
  {
    int n = path.size();
    double[][] c = new double[n][2];
    for (int i = 0; i < n; i++)
    {
      c[i][0] = path.get(i).x * scale + scale / 2.0;
      c[i][1] = path.get(i).y * scale + scale / 2.0;
    }
    double side = Math.max(3.0, scale / 4.0);
    double[][] out = new double[n][2];
    for (int i = 0; i < n; i++)
    {
      int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
      double dx = c[b][0] - c[a][0], dy = c[b][1] - c[a][1], len = Math.max(1e-9, Math.hypot(dx, dy));
      out[i][0] = c[i][0] - dy / len * side;
      out[i][1] = c[i][1] + dx / len * side;
    }
    if (n >= 2)
    {
      pullIn(out, 0, 1, scale);
      pullIn(out, n - 1, n - 2, scale);
    }
    return out;
  }

  // Move point 'i' towards point 'j' by part of a tile (at most half way)
  private static void pullIn(double[][] pts, int i, int j, int scale)
  {
    double dx = pts[j][0] - pts[i][0], dy = pts[j][1] - pts[i][1], len = Math.hypot(dx, dy);
    if (len <= 1e-9) return;
    double by = Math.min(len / 2.0, scale * 0.45);
    pts[i][0] += dx / len * by;
    pts[i][1] += dy / len * by;
  }

  // The point a fraction 't' of the way along a line
  private static double[] along(double[][] pts, double t)
  {
    double total = 0.0;
    for (int i = 1; i < pts.length; i++) total += Math.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1]);
    double want = total * t;
    for (int i = 1; i < pts.length; i++)
    {
      double seg = Math.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1]);
      if (want <= seg || i == pts.length - 1)
      {
        double f = seg <= 1e-9 ? 0.0 : Math.min(1.0, want / seg);
        return new double[] { pts[i - 1][0] + (pts[i][0] - pts[i - 1][0]) * f, pts[i - 1][1] + (pts[i][1] - pts[i - 1][1]) * f };
      }
      want -= seg;
    }
    return pts[pts.length - 1].clone();
  }

  // The first 'n' points of a line as a shape to draw
  private static java.awt.geom.Path2D polyline(double[][] pts, int n)
  {
    java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
    path.moveTo(pts[0][0], pts[0][1]);
    for (int i = 1; i < n; i++) path.lineTo(pts[i][0], pts[i][1]);
    return path;
  }

  private static int cartSize(int scale)
  {
    return Math.max(6, scale / 3);
  }

  // Distance from point (px, py) to the segment a-b
  private static double toSegment(double px, double py, double[] a, double[] b)
  {
    double dx = b[0] - a[0], dy = b[1] - a[1];
    double len2 = dx * dx + dy * dy;
    double t = len2 <= 0 ? 0 : Math.max(0.0, Math.min(1.0, ((px - a[0]) * dx + (py - a[1]) * dy) / len2));
    return Math.hypot(px - (a[0] + t * dx), py - (a[1] + t * dy));
  }

  // Trade view: a cart or route at pixel (px, py), if any; carts first.
  //  Returns true if something was picked.
  private boolean pickTrade(int px, int py)
  {
    int scale = tileSize();
    double best = Double.MAX_VALUE;
    Trade.Shipment cart = null;
    for (Trade.Shipment sh : tm.getTrade().getInTransit())
    {
      double[] c = cartPoint(sh, scale);
      double d = Math.hypot(px - c[0], py - c[1]);
      if (d <= cartSize(scale) / 2.0 + 3 && d < best)
      {
        best = d;
        cart = sh;
      }
    }
    if (cart != null)
    {
      picked_cart = cart;
      picked_route = null;
      return true;
    }
    Map<String, double[]> routes = tradeRoutes();
    double most = 1.0;
    for (double[] r : routes.values()) most = Math.max(most, r[4]);
    double[] hit = null;
    best = Double.MAX_VALUE;
    for (double[] r : routes.values())
    {
      Coordinate from = tm.getCoordinate((int)r[0], (int)r[1]), to = tm.getCoordinate((int)r[2], (int)r[3]);
      double[][] line = routeLine(pathOf(from, to), scale);
      double d = Double.MAX_VALUE;
      for (int i = 1; i < line.length; i++) d = Math.min(d, toSegment(px, py, line[i - 1], line[i]));
      if (d <= routeWidth(r[4], most) / 2.0 + 3 && d < best)
      {
        best = d;
        hit = r;
      }
    }
    if (hit != null)
    {
      picked_route = new Coordinate[] { tm.getCoordinate((int)hit[0], (int)hit[1]), tm.getCoordinate((int)hit[2], (int)hit[3]) };
      picked_cart = null;
      return true;
    }
    return false;
  }

  // A route along 'line', with an arrow head at its end
  private static void drawRoute(Graphics2D g, double[][] line, float width, Color color)
  {
    int n = line.length;
    double[] end = line[n - 1], before = line[n - 2];
    double dx = end[0] - before[0], dy = end[1] - before[1], len = Math.max(1.0, Math.hypot(dx, dy));
    double ux = dx / len, uy = dy / len;
    double head = Math.max(8.0, width * 2.2);
    g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 200));
    g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    // The line stops short of the arrow head
    double[][] body = new double[n][];
    for (int i = 0; i < n; i++) body[i] = line[i].clone();
    double back = Math.min(head * 0.8, len * 0.9);
    body[n - 1][0] -= ux * back;
    body[n - 1][1] -= uy * back;
    g.draw(polyline(body, n));
    Polygon arrow = new Polygon();
    arrow.addPoint((int)end[0], (int)end[1]);
    arrow.addPoint((int)(end[0] - ux * head - uy * head * 0.55), (int)(end[1] - uy * head + ux * head * 0.55));
    arrow.addPoint((int)(end[0] - ux * head + uy * head * 0.55), (int)(end[1] - uy * head - ux * head * 0.55));
    g.fillPolygon(arrow);
  }

  private void drawTradeLegend(Graphics2D g, int scale)
  {
    String[] labels = { "Within a state", "Between states", "Independent", "Cart on the road",
                        "Grows more food than it eats", "Fed by its settlement" };
    g.setFont(new Font("SansSerif", Font.PLAIN, 11));
    FontMetrics fm = g.getFontMetrics();
    int w = 0;
    for (String l : labels) w = Math.max(w, fm.stringWidth(l));
    int row = fm.getHeight() + 2;
    int box_w = w + 40, box_h = row * labels.length + 8;
    // Below the map if there's room, else in its bottom-right corner
    int map_h = tm.getHeight() * scale;
    int x = 6, y = map_h + 8;
    if (canvas == null || y + box_h > canvas.getHeight())
    {
      x = tm.getWidth() * scale - box_w - 6;
      y = map_h - box_h - 6;
    }
    g.setColor(new Color(255, 255, 255, 225));
    g.fillRoundRect(x, y, box_w, box_h, 8, 8);
    g.setColor(new Color(80, 80, 80));
    g.setStroke(new BasicStroke(1f));
    g.drawRoundRect(x, y, box_w, box_h, 8, 8);
    for (int i = 0; i < labels.length; i++)
    {
      int ly = y + 6 + i * row + fm.getAscent();
      int sx = x + 8, sy = ly - fm.getAscent() / 2 - 1;
      if (i < 3)
      {
        g.setColor(i == 0 ? DOMESTIC : i == 1 ? FOREIGN : STATELESS);
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(sx, sy, sx + 20, sy);
      }
      else if (i == 3)
      {
        g.setColor(new Color(255, 210, 60));
        g.fillOval(sx + 6, sy - 4, 8, 8);
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(1f));
        g.drawOval(sx + 6, sy - 4, 8, 8);
      }
      else
      {
        g.setColor(i == 4 ? FEEDS : FED);
        g.fillRect(sx + 4, sy - 5, 12, 10);
      }
      g.setColor(Color.BLACK);
      g.drawString(labels[i], sx + 28, ly);
    }
  }

  // The edge of tile (x, y) on side 'd' ({0,-1} north, {0,1} south, ...)
  private static void drawEdge(Graphics2D g, int x, int y, int[] d, int scale)
  {
    int x0 = x * scale, y0 = y * scale, x1 = x0 + scale, y1 = y0 + scale;
    if (d[1] == -1) g.drawLine(x0, y0, x1, y0);
    if (d[1] == 1) g.drawLine(x0, y1, x1, y1);
    if (d[0] == -1) g.drawLine(x0, y0, x0, y1);
    if (d[0] == 1) g.drawLine(x1, y0, x1, y1);
  }

  // Settlements view: each settlement's name by its seat
  private void drawSettlementNames(Graphics2D g)
  {
    int scale = tileSize();
    Object old_aa = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setFont(new Font("SansSerif", Font.BOLD, Math.max(11, Math.min(15, scale - 4))));
    FontMetrics fm = g.getFontMetrics();
    // Each settlement's outline: a dark edge wherever a tile of it meets one
    //  that isn't
    Stroke old_stroke = g.getStroke();
    g.setStroke(new BasicStroke(2));
    g.setColor(new Color(30, 30, 30));
    for (Settlement s : tm.getSettlementGroups())
    {
      for (Tile t : s.getTiles())
      {
        Coordinate c = t.getCoordinate();
        int x0 = c.x * scale, y0 = c.y * scale, x1 = x0 + scale, y1 = y0 + scale;
        if (tm.settlementOf(tm.getCoordinate(c.x, c.y - 1)) != s) g.drawLine(x0, y0, x1, y0);
        if (tm.settlementOf(tm.getCoordinate(c.x, c.y + 1)) != s) g.drawLine(x0, y1, x1, y1);
        if (tm.settlementOf(tm.getCoordinate(c.x - 1, c.y)) != s) g.drawLine(x0, y0, x0, y1);
        if (tm.settlementOf(tm.getCoordinate(c.x + 1, c.y)) != s) g.drawLine(x1, y0, x1, y1);
      }
    }
    g.setStroke(old_stroke);
    int map_width = tm.getWidth() * scale;
    for (Settlement s : tm.getSettlementGroups())
    {
      String label = s.getName();
      int x = s.getSeat().x * scale + scale / 2 - fm.stringWidth(label) / 2;
      // Kept inside the map
      x = Math.max(3, Math.min(map_width - fm.stringWidth(label) - 3, x));
      int y = s.getSeat().y * scale - 4;
      if (y - fm.getAscent() < 0) y = s.getSeat().y * scale + scale + fm.getAscent() + 2;
      int w = fm.stringWidth(label);
      g.setColor(new Color(255, 255, 255, 210));
      g.fillRoundRect(x - 3, y - fm.getAscent(), w + 6, fm.getAscent() + fm.getDescent(), 6, 6);
      g.setColor(Color.BLACK);
      g.drawString(label, x, y);
    }
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, old_aa);
  }

  // Settlement Score view colors: red (poor) through yellow to green (good).
  //  Sea is pale blue; land too close to a settlement is grey.
  private static Color siteColor(SiteScore s)
  {
    if (!s.valid)
    {
      return s.reason != null && s.reason.startsWith("Can't settle on water")
        ? new Color(200, 215, 230) : new Color(205, 205, 205);
    }
    // Most real sites score 0.3-0.9, so stretch that range over the colors
    float t = (float)Math.max(0.0, Math.min(1.0, (s.total - 0.3) / 0.6));
    return Color.getHSBColor(0.33f * t, 0.65f, 0.95f);
  }

  // Add any new event log lines to the log panel
  private void refreshLog()
  {
    ArrayList<String> lines = tm.getEventLog();
    if (log_lines_shown == lines.size())
    {
      return;
    }
    StringBuilder sb = new StringBuilder();
    for (int i = log_lines_shown; i < lines.size(); i++)
    {
      sb.append(lines.get(i)).append('\n');
    }
    log_area.append(sb.toString());
    log_area.setCaretPosition(log_area.getDocument().getLength());
    log_lines_shown = lines.size();
  }

  // ---------------------------------------------------------------------
  // Events
  // ---------------------------------------------------------------------

  private void runEvent()
  {
    String event = (String)event_box.getSelectedItem();
    if (selected == null)
    {
      guiLog("Run event '" + event + "' pressed with no tile selected");
      tm.logEvent("Select a tile on the map first, then run the event on it.");
      printMap();
      return;
    }
    guiLog("Run event '" + event + "' on tile " + selected);
    if (EVENT_ORDER.equals(event))
    {
      // Pause while the dialog is open
      boolean was_running = run_timer.isRunning();
      run_timer.stop();
      orderExpeditionDialog();
      if (was_running) run_timer.start();
    }
    else if (EVENT_LAUNCH.equals(event))
    {
      launchReadyExpedition();
    }
    else if (EVENT_CANCEL.equals(event))
    {
      ArrayList<Project> active = tm.getActiveProjects(selected);
      if (active.isEmpty())
      {
        tm.logEvent("No projects to cancel at " + selected);
      }
      for (Project p : active)
      {
        p.cancel(tm, "cancelled from the GUI");
        // Otherwise the village would just start building again next week
        if (p.getKind() == Project.Kind.INFRASTRUCTURE)
        {
          tm.getTile(selected).setAutoUpgrade(false);
          tm.logEvent(selected + " stopped building up its infrastructure (" + EVENT_BUILD + " to restart)");
        }
      }
    }
    else if (EVENT_BUILD.equals(event))
    {
      Tile t = tm.getTile(selected);
      boolean on = !t.getAutoUpgrade();
      t.setAutoUpgrade(on);
      if (!on)
      {
        Project p = tm.getConstruction(selected);
        if (p != null) p.cancel(tm, "building turned off from the GUI");
      }
      tm.logEvent(selected + (on ? " will build up its infrastructure when it can"
                                 : " stopped building up its infrastructure"));
      if (on && tm.startConstruction(selected) == null)
      {
        tm.logEvent(selected + " can't start building yet (see the Geography view for what's missing)");
      }
    }
    printMap();
  }

  // Ask what expedition the selected settlement should prepare, then order it
  private void orderExpeditionDialog()
  {
    Tile home = tm.getTile(selected);
    Population pop = home.getPopulation();
    if (pop.getPopulation() == 0)
    {
      tm.logEvent("Nobody lives at " + selected + " to order an expedition from.");
      return;
    }
    int settlers = pop.queryNumOfOccupation(Occupation.FARMER)
                 + pop.queryNumOfOccupation(Occupation.LABORER)
                 + pop.queryNumOfOccupation(Occupation.PEASANT);

    // Everyone going has to come from the village's adults (see
    //  TileManager.orderExpedition): defaults that fit, and a total shown
    int adults = TileManager.expeditionAdults(home);
    int def_scouts = Math.min(2, Math.max(1, adults));
    int def_guards = Math.max(0, Math.min(4, adults - def_scouts));
    int def_settlers = Math.max(0, Math.min(Math.min(14, settlers), adults - def_scouts - def_guards));
    JSpinner scout_spinner = new JSpinner(new SpinnerNumberModel(def_scouts, 1, 50, 1));
    JSpinner guard_spinner = new JSpinner(new SpinnerNumberModel(def_guards, 0, 50, 1));
    JSpinner set_spinner = new JSpinner(new SpinnerNumberModel(def_settlers, 0, Math.max(settlers, 0), 1));
    JSpinner week_spinner = new JSpinner(new SpinnerNumberModel(12, 1, 52, 1));
    JCheckBox auto_box = new JCheckBox("Leave as soon as it's ready", true);
    JPanel form = new JPanel(new GridLayout(0, 2, 8, 6));
    form.add(new JLabel("Scouts (" + pop.queryNumOfOccupation(Occupation.SCOUT) + " here)"));
    form.add(scout_spinner);
    form.add(new JLabel("Guards (" + pop.queryNumOfOccupation(Occupation.GUARD) + " here)"));
    form.add(guard_spinner);
    form.add(new JLabel("Settlers (" + settlers + " farmers/laborers/peasants)"));
    form.add(set_spinner);
    form.add(new JLabel("Weeks of food (" + home.getResourceQuantity(Resource.BREAD) + " bread here)"));
    form.add(week_spinner);
    form.add(new JLabel("Launch"));
    form.add(auto_box);
    form.add(new JLabel("<html><i>Each person needs 1 tool; each guard also needs a weapon.<br>"
      + "Missing people are trained and missing kit is made here.<br>"
      + "Scouts + guards + settlers can't be more than the " + adults + " adults here.</i></html>"));
    guiLog("Order expedition dialog opened for " + selected + ": " + pop.getPopulation() + " people, "
      + adults + " adults, " + settlers + " possible settlers, " + home.getResourceQuantity(Resource.BREAD) + " bread");
    int choice = JOptionPane.showConfirmDialog(frame, form, "Order expedition from " + selected,
      JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
    if (choice == JOptionPane.OK_OPTION)
    {
      guiLog("Order expedition dialog: OK, scouts=" + scout_spinner.getValue() + ", guards="
        + guard_spinner.getValue() + ", settlers=" + set_spinner.getValue() + ", weeks of food="
        + week_spinner.getValue() + ", auto launch=" + auto_box.isSelected());
      tm.orderExpedition(selected, (Integer)scout_spinner.getValue(), (Integer)guard_spinner.getValue(),
        (Integer)set_spinner.getValue(), (Integer)week_spinner.getValue(), auto_box.isSelected());
    }
    else
    {
      guiLog("Order expedition dialog: cancelled");
    }
  }

  // The most recent construction project at 'c'
  private Project latestConstruction(Coordinate c)
  {
    Project last = null;
    for (Project p : tm.getProjects())
    {
      if (p.getHome() == c && p.getKind() == Project.Kind.INFRASTRUCTURE) last = p;
    }
    return last;
  }

  // Upkeep for 'level', for display
  private static String upkeepText(int level)
  {
    if (level <= 0) return "None";
    String labor = String.format("%.2f workers a week", Infrastructure.upkeepLaborPerWeek(level));
    Map<Resource, Integer> m = Infrastructure.upkeepPerYear(level);
    if (m.isEmpty()) return labor;
    ArrayList<String> parts = new ArrayList<String>();
    for (Map.Entry<Resource, Integer> e : m.entrySet())
    {
      parts.add(String.format("%,d %s", e.getValue(), resourceName(e.getKey())));
    }
    return labor + ", " + String.join(", ", parts) + " / year";
  }

  // Launch an expedition that's ready and waiting at the selected tile
  private void launchReadyExpedition()
  {
    boolean any = false;
    for (Project p : tm.getActiveProjects(selected))
    {
      any = true;
      if (p.getStatus() == Project.Status.READY)
      {
        p.launch(tm);
        return;
      }
    }
    tm.logEvent(any ? "The expedition at " + selected + " isn't ready yet"
                    : "No expedition has been ordered at " + selected);
  }

  // ---------------------------------------------------------------------
  // Tile details
  // ---------------------------------------------------------------------

  private void refreshInfo()
  {
    String html;
    if (map == MapType.TRADE && picked_cart != null)
    {
      html = cartDetails(picked_cart);
    }
    else if (map == MapType.TRADE && picked_route != null)
    {
      html = routeDetails(picked_route[0], picked_route[1]);
    }
    else if (selected == null)
    {
      html = "<p>Click a tile on the map to see its details.</p>"
           + "<p>What is shown depends on the view picked at the top.</p>";
    }
    else
    {
      Tile tile = tm.getTile(selected);
      StringBuilder sb = new StringBuilder();
      State realm = tm.getState(selected);
      if (map == MapType.STATE && realm != null && !realm.getMembers().isEmpty())
      {
        sb.append("<h2 style='margin-bottom:0'>").append(swatch(realm.getColor())).append(" ")
          .append(escape(realm.getName())).append("</h2>");
        Settlement here = tile.getSettlement();
        sb.append("<p style='margin-top:2px;color:#666666'>").append(titleCase(realm.getType().name())).append(" of ")
          .append(realm.getMembers().size()).append(realm.getMembers().size() == 1 ? " settlement" : " settlements")
          .append(" &middot; clicked tile (").append(selected.x).append(", ").append(selected.y).append(")")
          .append(here != null ? " in " + escape(here.getName()) : "").append("</p>");
      }
      else if ((map == MapType.SETTLEMENT || map == MapType.TRADE) && tile.getSettlement() != null)
      {
        sb.append("<h2 style='margin-bottom:0'>").append(escape(tile.getSettlement().getName())).append("</h2>");
        sb.append("<p style='margin-top:2px;color:#666666'>Settlement of ").append(tile.getSettlement().getTiles().size())
          .append(tile.getSettlement().getTiles().size() == 1 ? " tile" : " tiles").append(" &middot; clicked tile (")
          .append(selected.x).append(", ").append(selected.y).append(")</p>");
      }
      else
      sb.append("<h2 style='margin-bottom:0'>Tile (").append(selected.x).append(", ").append(selected.y).append(")</h2>");
      if (((map != MapType.SETTLEMENT && map != MapType.TRADE) || tile.getSettlement() == null)
          && (map != MapType.STATE || realm == null || realm.getMembers().isEmpty()))
      sb.append("<p style='margin-top:2px;color:#666666'>").append(titleCase(tile.getTileType().name()))
        .append(" &middot; ").append(viewName()).append(" view</p>");
      switch (map)
      {
        case GEOGRAPHIC:
          appendGeography(sb, tile);
          break;
        case STATE:
          appendState(sb, tile);
          break;
        case POPULATION:
          appendPopulation(sb, tile);
          break;
        case SITE:
          appendSite(sb, tile);
          break;
        case SETTLEMENT:
          appendSettlement(sb, tile);
          break;
        case TRADE:
          appendTradeView(sb, tile);
          break;
        case ROADS:
          appendRoads(sb, tile);
          break;
        default:
          appendOverview(sb, tile);
          break;
      }
      appendExpeditions(sb);
      if (map == MapType.SETTLEMENT && tile.getSettlement() != null)
      {
        for (Tile t : tile.getSettlement().getTiles()) appendProjects(sb, t.getCoordinate());
      }
      else
      {
        appendProjects(sb, selected);
      }
      html = sb.toString();
    }
    info.setText("<html><head><style>"
      + "body { font-family: sans-serif; font-size: 11pt; margin: 4px; }"
      + "h2 { margin-top: 0px; }"
      + "h3 { margin-top: 10px; margin-bottom: 2px; }"
      + "p { margin-top: 2px; margin-bottom: 2px; }"
      + "</style></head><body>" + html + "</body></html>");
    info.setCaretPosition(0);
    // Echo the details to the console when the user asks for them (a click,
    //  a view change, an event), not on every week that passes
    if (selected != null && !quiet_refresh && !html.equals(last_printed_details))
    {
      last_printed_details = html;
      System.out.println("GUI - Tile details now showing:");
      for (String line : htmlToText(html).split("\n"))
      {
        System.out.println("GUI -   " + line);
      }
    }
  }

  // Details last echoed to the console
  private String last_printed_details = "";
  // Set while redrawing after a week passes, so the details aren't echoed
  private boolean quiet_refresh = false;

  // Redraw after the simulation advanced, without echoing the details
  private void printMapQuietly()
  {
    quiet_refresh = true;
    try
    {
      printMap();
    }
    finally
    {
      quiet_refresh = false;
    }
  }

  // Print a GUI interaction to the console
  private static void guiLog(String message)
  {
    System.out.println("GUI - " + message);
  }

  // Rough plain-text version of the details HTML for the console
  private static String htmlToText(String html)
  {
    String t = html
      .replaceAll("(?i)<br\\s*/?>", "\n")
      .replaceAll("(?i)</(p|h2|h3|tr|table)>", "\n")
      .replaceAll("(?i)</td>", "  ")
      .replaceAll("<[^>]+>", "")
      .replace("&nbsp;", " ").replace("&times;", "x").replace("&middot;", "-")
      .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    StringBuilder out = new StringBuilder();
    for (String line : t.split("\n"))
    {
      String trimmed = line.trim();
      if (!trimmed.isEmpty())
      {
        out.append(trimmed).append("\n");
      }
    }
    return out.toString();
  }

  // DEFAULT view: a summary of everything on the tile
  private void appendOverview(StringBuilder sb, Tile tile)
  {
    State owner = tm.getState(selected);
    sb.append("<table>");
    row(sb, "Terrain", titleCase(tile.getTileType().name()));
    if (tile.getColor() != null)
    {
      Color c = tile.getColor();
      row(sb, "Map color", swatch(c) + " " + c.getRed() + ", " + c.getGreen() + ", " + c.getBlue());
    }
    row(sb, "Population", String.format("%,d (%,d children)", tile.getPopulation().getPopulation(),
      tile.getPopulation().getChildCount()));
    row(sb, "Infrastructure", tile.getInfrastructureLevel() + " / " + Tile.max_infrastructure);
    row(sb, "Owner", owner == null ? "Unclaimed" : escape(stateName(owner)));
    row(sb, "Settlement", tm.isSettlement(selected) ? "Yes" : "No");
    sb.append("</table>");

    sb.append("<h3>Stockpile</h3>");
    appendResources(sb, tile);
    appendMarket(sb, tile);
    appendTrade(sb, tile);
  }

  // The selected settlement's market (see Market): prices in BREAD, and
  //  how each job is doing
  private void appendMarket(StringBuilder sb, Tile tile)
  {
    if (!tm.isSettlement(selected) || tile.getPopulation().getPopulation() == 0) return;
    MarketPlace place = tile.marketPlace();
    Market m = tile.getMarket();
    Settlement g = tile.getSettlement();
    sb.append("<h3>Market").append(g != null && g.getTiles().size() > 1 ? " (all of " + escape(g.getName()) + ")" : "")
      .append("</h3><table>");
    row(sb, "Village purse", String.format("%,.0f bread (takes about %,.0f a week)",
      m.commons(place, Resource.BREAD), m.getVillageIncome()));
    sb.append("</table><table><tr><th align=left>Good</th><th align=right>Price</th>"
      + "<th align=right>Offered</th><th align=right>Wanted</th><th align=right>Sold</th></tr>");
    for (Resource r : Resource.values())
    {
      if (r == Resource.BREAD || !Trade.tradable(r)) continue;
      double o = m.getOffered().getOrDefault(r, 0.0), w = m.getWanted().getOrDefault(r, 0.0);
      if (o < 0.5 && w < 0.5) continue;
      double ratio = m.price(r) / Market.reference(r);
      String color = ratio > 1.5 ? "#c62828" : ratio < 0.67 ? "#2e7d32" : "#000000";
      sb.append(String.format("<tr><td>%s</td><td align=right><span style='color:%s'>%.2f</span></td>"
        + "<td align=right>%,.0f</td><td align=right>%,.0f</td><td align=right>%,.0f</td></tr>",
        resourceName(r), color, m.price(r), o, w, m.getSold().getOrDefault(r, 0.0)));
    }
    sb.append("</table><table><tr><th align=left>Job</th><th align=right>Earns / week</th>"
      + "<th align=right>Fed by others</th><th align=right>Purse</th></tr>");
    for (Occupation o : Occupation.values())
    {
      int n = place.countOf(o);
      if (n <= 0) continue;
      double bread = m.held(o, Resource.BREAD);
      String purse = bread < 0 ? String.format("<span style='color:#c62828'>owes %,.0f</span>", -bread)
                               : String.format("%,.0f", bread);
      double helped = m.getRelief(o);
      sb.append(String.format("<tr><td>%s (%d)</td><td align=right>%.1f</td><td align=right>%s</td><td align=right>%s</td></tr>",
        titleCase(o.name()), n, m.getIncome(o),
        helped >= 0.05 ? String.format("<span style='color:#c62828'>%.1f</span>", helped) : "-", purse));
    }
    sb.append("</table>");
  }

  // What the selected settlement is buying, has on the way, and has traded
  //  this year (see Trade)
  private void appendTrade(StringBuilder sb, Tile tile)
  {
    if (!tm.isSettlement(selected)) return;
    Trade trade = tm.getTrade();
    // A settlement trades as one, from its seat
    Coordinate here = tm.seatOf(selected);
    ArrayList<String> lines = new ArrayList<String>();
    if (tile.getSpecialty() != null)
    {
      lines.add("Works for trade: " + titleCase(tile.getSpecialty().name()) + "s");
    }
    for (Map.Entry<Resource, Integer> o : trade.getOrders(selected).entrySet())
    {
      String unmet = trade.getUnmetWeeks(selected, o.getKey()) > 0
        ? " &mdash; <span style='color:#c62828'>nobody nearby sells any (" + trade.getUnmetWeeks(selected, o.getKey())
          + " weeks)</span>" : "";
      lines.add(String.format("Buying %,d %s", o.getValue(), resourceName(o.getKey())) + unmet);
    }
    for (Trade.Shipment s : trade.getInTransit())
    {
      if (s.to != here) continue;
      lines.add(String.format("On the way from %s: %s (week %d)", s.from, s.goods, s.arrives));
    }
    if (tile.getFoodExportsPerWeek() >= 1.0)
    {
      lines.add(String.format("Sells about %.0f food a week", tile.getFoodExportsPerWeek()));
    }
    for (Map.Entry<String, Map<Resource, Integer>> e : trade.getYearSold().entrySet())
    {
      String[] ends = e.getKey().split(">");
      if (ends[0].equals(here.toString()))
      {
        lines.add("Sold to " + ends[1] + " this year: " + e.getValue());
      }
      else if (ends[1].equals(here.toString()))
      {
        lines.add("Bought from " + ends[0] + " this year: " + e.getValue());
      }
    }
    if (lines.isEmpty()) return;
    sb.append("<h3>Trade</h3><table>");
    for (String l : lines) sb.append("<tr><td>").append(l).append("</td></tr>");
    sb.append("</table>");
  }

  // STATE view: a state and everything it rules ('here': the settlement
  //  that was clicked, shown in bold)
  private void appendRealm(StringBuilder sb, State realm, Settlement here)
  {
    java.util.List<Settlement> members = new ArrayList<Settlement>(realm.getMembers());
    members.sort((a, b) -> b.getPopulation() - a.getPopulation());
    int people = 0, children = 0, cap = 0, tiles = 0, fields = 0, field_cap = 0, need = 0, food = 0;
    double purses = 0.0;
    Map<Integer, Integer> levels = new TreeMap<Integer, Integer>();
    Map<Occupation, Integer> jobs = new EnumMap<Occupation, Integer>(Occupation.class);
    Map<Resource, Integer> stock = new EnumMap<Resource, Integer>(Resource.class);
    for (Settlement g : members)
    {
      people += g.getPopulation();
      children += g.getChildCount();
      cap += g.getPopulationCap();
      tiles += g.getTiles().size();
      need += g.getBreadNeededPerWeek();
      food += g.getResourceQuantity(Resource.BREAD) + g.getResourceQuantity(Resource.MEAT);
      purses += g.getMarket().commons(g, Resource.BREAD);
      for (Tile t : g.getTiles())
      {
        fields += (int)t.getFields();
        field_cap += t.getFieldCapacity();
        levels.merge(t.getInfrastructureLevel(), 1, Integer::sum);
      }
      for (Occupation o : Occupation.values())
      {
        int n = g.countOf(o);
        if (n > 0) jobs.merge(o, n, Integer::sum);
      }
      for (Map.Entry<Resource, Integer> e : g.getStore().entrySet()) stock.merge(e.getKey(), e.getValue(), Integer::sum);
    }
    StringBuilder lv = new StringBuilder();
    for (Map.Entry<Integer, Integer> e : levels.entrySet())
    {
      if (lv.length() > 0) lv.append(", ");
      lv.append(e.getValue()).append(" at ").append(e.getKey());
    }
    Settlement capital = realm.getCapital();
    sb.append("<table>");
    row(sb, "Capital", capital == null ? "None" : escape(capital.getName()) + " " + capital.getSeat());
    row(sb, "Founded", realm.getFounded() <= 0 ? "Before records" : "Year " + (realm.getFounded() / Sim.WEEKS_PER_YEAR)
      + ", week " + (realm.getFounded() % Sim.WEEKS_PER_YEAR + 1));
    row(sb, "Population", String.format("%,d (%,d adults, %,d children)", people, people - children, children));
    row(sb, "Room for", String.format("%,d people", cap));
    row(sb, "Land", String.format("%,d tiles ruled, %,d of them settled", tm.territorySize(realm), tiles));
    row(sb, "Infrastructure", lv.toString());
    if (field_cap > 0) row(sb, "Fields", String.format("%,d of %,d cleared", fields, field_cap));
    row(sb, "Food", need > 0 ? String.format("%,d (%.1f weeks)", food, (double)food / need) : String.format("%,d", food));
    row(sb, "Village purses", String.format("%,.0f bread", purses));
    row(sb, "Policies", "None yet: each settlement governs itself");
    sb.append("</table>");

    sb.append("<h3>Settlements</h3><table><tr><th align=left>Name</th><th align=right>Tiles</th>"
      + "<th align=right>People</th><th align=right>Top level</th><th align=right>Food (weeks)</th><th align=right>Wheat</th></tr>");
    for (Settlement g : members)
    {
      String name = escape(g.getName()) + (g == capital ? " (capital)" : "");
      if (g == here) name = "<b>" + name + "</b>";
      int n = g.getBreadNeededPerWeek();
      double weeks = n > 0 ? (double)(g.getResourceQuantity(Resource.BREAD) + g.getResourceQuantity(Resource.MEAT)) / n : 0.0;
      sb.append(String.format("<tr><td>%s</td><td align=right>%d</td><td align=right>%,d</td><td align=right>%d</td>"
        + "<td align=right>%.1f</td><td align=right>%.2f</td></tr>",
        name, g.getTiles().size(), g.getPopulation(), g.getHighestLevel(), weeks, g.getMarket().price(Resource.WHEAT)));
    }
    sb.append("</table>");

    sb.append("<h3>Jobs</h3><table>");
    for (Map.Entry<Occupation, Integer> e : jobs.entrySet()) row(sb, titleCase(e.getKey().name()), String.format("%,d", e.getValue()));
    sb.append("</table>");

    sb.append("<h3>Stockpiles (all settlements)</h3><table>");
    for (Map.Entry<Resource, Integer> e : stock.entrySet())
    {
      if (e.getValue() != 0) row(sb, resourceName(e.getKey()), String.format("%,d", e.getValue()));
    }
    sb.append("</table>");
  }

  // TRADE view: the clicked tile's food, its settlement's trade with other
  //  settlements in the last year (by partner and good), carts on the road,
  //  and its state's trade within and beyond its borders
  private void appendTradeView(StringBuilder sb, Tile tile)
  {
    Settlement g = tile.getSettlement();
    if (g == null)
    {
      sb.append("<p>Nobody lives here. Click a settlement to see its trade.</p>");
      appendTradeSummary(sb);
      return;
    }
    double grown = tile.getFoodGrown(), eaten = tile.getFoodEaten();
    sb.append("<table>");
    row(sb, "Settlement", escape(g.getName()) + (g.getState() != null ? " (" + escape(g.getState().getName()) + ")" : " (independent)"));
    row(sb, "This tile grows", String.format("%,.0f food a week (wheat and meat)", grown));
    row(sb, "Its people eat", String.format("%,.0f a week", eaten));
    row(sb, "So it", grown >= eaten ? String.format("feeds others in %s: %,.0f a week spare", escape(g.getName()), grown - eaten)
                                    : String.format("is fed by the rest of %s: %,.0f a week", escape(g.getName()), eaten - grown));
    sb.append("</table>");

    // Within the settlement: which tiles feed which
    if (g.getTiles().size() > 1)
    {
      int feeders = 0, fed = 0;
      double spare = 0.0, short_by = 0.0;
      for (Tile t : g.getTiles())
      {
        double d = t.getFoodGrown() - t.getFoodEaten();
        if (d >= 0) { feeders++; spare += d; } else { fed++; short_by -= d; }
      }
      sb.append("<h3>Inside ").append(escape(g.getName())).append("</h3><table>");
      row(sb, "Tiles that feed others", String.format("%d (%,.0f food a week spare)", feeders, spare));
      row(sb, "Tiles fed by them", String.format("%d (%,.0f a week short)", fed, short_by));
      Market m = g.getMarket();
      double traded = 0.0;
      for (Map.Entry<Resource, Double> e : m.getSold().entrySet()) traded += e.getValue() * m.price(e.getKey());
      row(sb, "Market last week", String.format("%,.0f bread worth of goods sold", traded));
      sb.append("</table>");
    }

    // With other settlements, last year
    Coordinate seat = g.getSeat();
    Map<String, Map<Resource, Integer>> sold = new TreeMap<String, Map<Resource, Integer>>();
    Map<String, Map<Resource, Integer>> bought = new TreeMap<String, Map<Resource, Integer>>();
    double out_value = 0.0, in_value = 0.0;
    for (Trade.Sale sale : tm.getTrade().getHistory())
    {
      if (sale.from == seat)
      {
        sold.computeIfAbsent(partnerName(sale.to), k -> new EnumMap<Resource, Integer>(Resource.class)).merge(sale.good, sale.qty, Integer::sum);
        out_value += sale.value();
      }
      else if (sale.to == seat)
      {
        bought.computeIfAbsent(partnerName(sale.from), k -> new EnumMap<Resource, Integer>(Resource.class)).merge(sale.good, sale.qty, Integer::sum);
        in_value += sale.value();
      }
    }
    sb.append("<h3>With other settlements (last 52 weeks)</h3>");
    if (sold.isEmpty() && bought.isEmpty())
    {
      sb.append("<p>No trade.</p>");
    }
    else
    {
      sb.append("<table>");
      row(sb, "Sold", String.format("%,.0f bread worth", out_value));
      row(sb, "Bought", String.format("%,.0f bread worth", in_value));
      for (Map.Entry<String, Map<Resource, Integer>> e : sold.entrySet()) row(sb, "To " + e.getKey(), goodsList(e.getValue()));
      for (Map.Entry<String, Map<Resource, Integer>> e : bought.entrySet()) row(sb, "From " + e.getKey(), goodsList(e.getValue()));
      sb.append("</table>");
    }
    ArrayList<String> carts = new ArrayList<String>();
    for (Trade.Shipment sh : tm.getTrade().getInTransit())
    {
      if (sh.to != seat && sh.from != seat) continue;
      long weeks = Math.max(0, sh.arrives - Sim.getTick());
      carts.add((sh.to == seat ? "From " + partnerName(sh.from) : "To " + partnerName(sh.to)) + ": " + goodsList(sh.goods)
        + ", " + (weeks <= 1 ? "arriving next week" : "arriving in " + weeks + " weeks"));
    }
    if (!carts.isEmpty())
    {
      sb.append("<h3>On the road</h3><table>");
      for (String c : carts) sb.append("<tr><td>").append(c).append("</td></tr>");
      sb.append("</table>");
    }
    appendTradeSummary(sb);
  }

  // "Year Y, Week W" for week 'tick'
  private static String dateOf(long tick)
  {
    return "Year " + (tick / Sim.WEEKS_PER_YEAR) + ", Week " + (tick % Sim.WEEKS_PER_YEAR + 1);
  }

  // "Halfield (Kingdom of Halfield)"
  private String placeName(Coordinate c)
  {
    Settlement g = tm.settlementOf(c);
    State st = tm.getState(c);
    String name = g == null ? c.toString() + " (no longer settled)" : escape(g.getName());
    return name + (g == null ? "" : st == null ? " (independent)" : " (" + escape(st.getName()) + ")");
  }

  private String routeKind(Coordinate a, Coordinate b)
  {
    State sa = tm.getState(a), sb = tm.getState(b);
    if (sa == null || sb == null) return "Involves an independent settlement";
    if (sa == sb) return "Within " + escape(sa.getName());
    return "Between " + escape(sa.getName()) + " and " + escape(sb.getName());
  }

  private static double goodsValue(Map<Resource, Integer> goods)
  {
    double v = 0.0;
    for (Map.Entry<Resource, Integer> e : goods.entrySet()) v += e.getValue() * Trade.VALUE.getOrDefault(e.getKey(), 0.0);
    return v;
  }

  // Trade view: a trade route clicked on the map, from 'a' (selling) to 'b'
  private String routeDetails(Coordinate a, Coordinate b)
  {
    StringBuilder sb = new StringBuilder();
    sb.append("<h2 style='margin-bottom:0'>Trade route</h2>");
    sb.append("<p style='margin-top:2px;color:#666666'>").append(routeKind(a, b)).append("</p>");
    Trade.Route way = tm.getTrade().route(tm, a, b);
    double use = 0.0, unworn = 0.0;
    for (int i = 1; i < way.path.size(); i++)
    {
      Tile t = tm.getTile(way.path.get(i));
      use += t.getRoadUse();
      unworn += Tile.travelTime(t.getTileType(), 1.0, t.getInfrastructureLevel());
    }
    int steps = Math.max(1, way.path.size() - 1);
    sb.append("<table>");
    row(sb, "Seller", placeName(a));
    row(sb, "Buyer", placeName(b));
    row(sb, "Way", way.by_land ? String.format("%d tiles by land (%.1f as the crow flies)", steps, a.distance(b))
                               : String.format("No way by land: %.1f tiles straight", a.distance(b)));
    row(sb, "Trip", String.format("%d %s by cart (%.0f minutes of travel)", way.weeks, way.weeks == 1 ? "week" : "weeks", way.minutes));
    if (way.by_land && unworn > 0)
    {
      double saved = 1.0 - way.minutes / Math.max(1e-9, unworn);
      row(sb, "Road", String.format("%,.0f use on average; %.0f%% quicker than unworn land", use / steps, Math.max(0.0, saved * 100)));
    }
    sb.append("</table>");

    Map<Resource, Integer> goods = new EnumMap<Resource, Integer>(Resource.class);
    Map<Resource, Integer> paid = new EnumMap<Resource, Integer>(Resource.class);
    int loads = 0;
    double value = 0.0;
    long first = -1, last = -1;
    for (Trade.Sale sale : tm.getTrade().getHistory())
    {
      if (sale.from != a || sale.to != b) continue;
      loads++;
      value += sale.value();
      goods.merge(sale.good, sale.qty, Integer::sum);
      for (Map.Entry<Resource, Integer> e : sale.payment.entrySet()) paid.merge(e.getKey(), e.getValue(), Integer::sum);
      if (first < 0) first = sale.tick;
      last = sale.tick;
    }
    sb.append("<h3>Last 52 weeks</h3><table>");
    row(sb, "Loads sold", String.format("%,d", loads));
    row(sb, "Goods", goods.isEmpty() ? "None" : goodsList(goods));
    row(sb, "Worth", String.format("%,.0f bread", value));
    row(sb, "Paid with", paid.isEmpty() ? "Nothing" : goodsList(paid));
    if (first >= 0)
    {
      row(sb, "First sale", dateOf(first));
      row(sb, "Latest sale", dateOf(last));
    }
    sb.append("</table>");

    ArrayList<String> carts = new ArrayList<String>();
    for (Trade.Shipment sh : tm.getTrade().getInTransit())
    {
      boolean out = sh.from == a && sh.to == b, back = sh.from == b && sh.to == a;
      if (!out && !back) continue;
      long left = Math.max(0, sh.arrives - Sim.getTick());
      carts.add((out ? "To " : "Back to ") + escape(tm.settlementOf(sh.to) != null ? tm.settlementOf(sh.to).getName() : sh.to.toString())
        + ": " + goodsList(sh.goods) + ", " + (left <= 1 ? "arriving next week" : "arriving in " + left + " weeks"));
    }
    sb.append("<h3>On the road now</h3>");
    if (carts.isEmpty()) sb.append("<p>None</p>");
    else
    {
      sb.append("<table>");
      for (String c : carts) sb.append("<tr><td>").append(c).append("</td></tr>");
      sb.append("</table>");
    }

    // The same two the other way round
    Map<Resource, Integer> back_goods = new EnumMap<Resource, Integer>(Resource.class);
    double back_value = 0.0;
    for (Trade.Sale sale : tm.getTrade().getHistory())
    {
      if (sale.from != b || sale.to != a) continue;
      back_goods.merge(sale.good, sale.qty, Integer::sum);
      back_value += sale.value();
    }
    sb.append("<h3>The other way</h3><p>");
    sb.append(back_goods.isEmpty() ? "Nothing sold the other way in the last 52 weeks."
      : String.format("%s sold %s (%,.0f bread worth)", partnerName(b), goodsList(back_goods), back_value));
    sb.append("</p><p style='color:#666666'>Click a tile to go back to tile details.</p>");
    return sb.toString();
  }

  // Trade view: a cart clicked on the map
  private String cartDetails(Trade.Shipment sh)
  {
    StringBuilder sb = new StringBuilder();
    boolean arrived = !tm.getTrade().getInTransit().contains(sh);
    long set_out = tripOf(sh)[1];
    // Which sale it's part of: the goods (seller to buyer) or the payment
    //  (buyer to seller), sold the week it set out
    String what = "Goods or payment for a sale";
    for (Trade.Sale sale : tm.getTrade().getHistory())
    {
      if (sale.tick != set_out) continue;
      if (sale.from == sh.from && sale.to == sh.to && sh.goods.containsKey(sale.good))
      {
        what = String.format("Goods sold by %s to %s", partnerName(sale.from), partnerName(sale.to));
        break;
      }
      if (sale.from == sh.to && sale.to == sh.from && sale.payment.equals(sh.goods))
      {
        what = String.format("Payment from %s for %,d %s bought from %s", partnerName(sale.to), sale.qty,
          resourceName(sale.good).toLowerCase(), partnerName(sale.from));
        break;
      }
    }
    sb.append("<h2 style='margin-bottom:0'>Cart on the road</h2>");
    sb.append("<p style='margin-top:2px;color:#666666'>").append(routeKind(sh.from, sh.to)).append("</p>");
    sb.append("<table>");
    row(sb, "From", placeName(sh.from));
    row(sb, "To", placeName(sh.to));
    row(sb, "Carrying", goodsList(sh.goods));
    row(sb, "Worth", String.format("%,.0f bread", goodsValue(sh.goods)));
    row(sb, "What for", what);
    row(sb, "Set out", dateOf(set_out));
    row(sb, "Arrives", dateOf(sh.arrives) + (arrived ? " (arrived)"
      : sh.arrives - Sim.getTick() <= 1 ? " (next week)" : " (in " + (sh.arrives - Sim.getTick()) + " weeks)"));
    row(sb, "Way", sh.path != null ? String.format("%d tiles by road (%.1f as the crow flies)", sh.path.size() - 1, sh.from.distance(sh.to))
                                   : String.format("%.1f tiles", sh.from.distance(sh.to)));
    sb.append("</table>");
    sb.append("<p style='color:#666666'>").append(arrived ? "It has arrived: its load is in the settlement's stockpile. " : "")
      .append("Click a tile to go back to tile details.</p>");
    return sb.toString();
  }

  // Trade between states in the last year: within each, and between them
  private void appendTradeSummary(StringBuilder sb)
  {
    Map<String, Double> by_pair = new TreeMap<String, Double>();
    for (Trade.Sale sale : tm.getTrade().getHistory())
    {
      State a = tm.getState(sale.from), b = tm.getState(sale.to);
      String an = a == null ? "Independent" : a.getName(), bn = b == null ? "Independent" : b.getName();
      String key = a == b && a != null ? "Within " + an : an + " to " + bn;
      by_pair.merge(key, sale.value(), Double::sum);
    }
    if (by_pair.isEmpty()) return;
    sb.append("<h3>Trade by state (last 52 weeks)</h3><table>");
    for (Map.Entry<String, Double> e : by_pair.entrySet()) row(sb, escape(e.getKey()), String.format("%,.0f bread worth", e.getValue()));
    sb.append("</table>");
  }

  // A settlement's name from its seat (or the tile, if it's gone)
  private String partnerName(Coordinate c)
  {
    Settlement g = tm.settlementOf(c);
    return g == null ? c.toString() : escape(g.getName());
  }

  private static String goodsList(Map<Resource, Integer> goods)
  {
    StringBuilder sb = new StringBuilder();
    for (Map.Entry<Resource, Integer> e : goods.entrySet())
    {
      if (sb.length() > 0) sb.append(", ");
      sb.append(String.format("%,d %s", e.getValue(), resourceName(e.getKey()).toLowerCase()));
    }
    return sb.toString();
  }

  // SETTLEMENTS view: the whole settlement the clicked tile is part of
  private void appendSettlement(StringBuilder sb, Tile tile)
  {
    Settlement g = tile.getSettlement();
    if (g == null)
    {
      sb.append("<p>Not part of a settlement.</p>");
      sb.append("<p>Settled tiles that touch side to side are one settlement: one stockpile, "
        + "one market, one food plan.</p>");
      return;
    }
    int adults = g.getPopulation() - g.getChildCount();
    int fields = 0, field_cap = 0;
    Map<Integer, Integer> levels = new TreeMap<Integer, Integer>();
    for (Tile t : g.getTiles())
    {
      fields += (int)t.getFields();
      field_cap += t.getFieldCapacity();
      levels.merge(t.getInfrastructureLevel(), 1, Integer::sum);
    }
    StringBuilder lv = new StringBuilder();
    for (Map.Entry<Integer, Integer> e : levels.entrySet())
    {
      if (lv.length() > 0) lv.append(", ");
      lv.append(e.getValue()).append(" at ").append(e.getKey());
    }
    int need = g.getBreadNeededPerWeek();
    int food = Food.total(tile);
    sb.append("<table>");
    row(sb, "Seat", g.getSeat().toString());
    row(sb, "Founded", g.getFounded() <= 0 ? "Before records" : "Year " + (g.getFounded() / Sim.WEEKS_PER_YEAR)
      + ", week " + (g.getFounded() % Sim.WEEKS_PER_YEAR + 1));
    row(sb, "Population", String.format("%,d (%,d adults, %,d children)", g.getPopulation(), adults, g.getChildCount()));
    row(sb, "Room for", String.format("%,d people", g.getPopulationCap()));
    row(sb, "Infrastructure", lv.toString());
    if (field_cap > 0) row(sb, "Fields", String.format("%,d of %,d cleared", fields, field_cap));
    row(sb, "Food", need > 0 ? String.format("%,d (%.1f weeks)", food, (double)food / need) : String.format("%,d", food));
    sb.append("</table>");

    // Its tiles, most built-up first
    java.util.List<Tile> tiles = new ArrayList<Tile>(g.getTiles());
    tiles.sort((a, b) -> a.getInfrastructureLevel() != b.getInfrastructureLevel()
      ? b.getInfrastructureLevel() - a.getInfrastructureLevel()
      : b.getPopulation().getPopulation() - a.getPopulation().getPopulation());
    sb.append("<h3>Tiles</h3><table><tr><th align=left>Tile</th><th align=left>Land</th><th align=right>Level</th>"
      + "<th align=right>People</th><th align=left>Mostly</th></tr>");
    for (Tile t : tiles)
    {
      Map<Occupation, Integer> jobs = new EnumMap<Occupation, Integer>(Occupation.class);
      for (Map.Entry<Creature, Integer> e : t.getPopulation().getCreatureList().entrySet())
      {
        jobs.merge(e.getKey().getOccupation(), e.getValue(), Integer::sum);
      }
      java.util.List<Map.Entry<Occupation, Integer>> top = new ArrayList<Map.Entry<Occupation, Integer>>(jobs.entrySet());
      top.sort((a, b) -> b.getValue() - a.getValue());
      StringBuilder mostly = new StringBuilder();
      for (int i = 0; i < Math.min(2, top.size()); i++)
      {
        if (i > 0) mostly.append(", ");
        mostly.append(titleCase(top.get(i).getKey().name())).append("s");
      }
      Coordinate c = t.getCoordinate();
      String name = (c == selected ? "<b>" : "") + "(" + c.x + ", " + c.y + ")" + (c == g.getSeat() ? " seat" : "")
        + (c == selected ? "</b>" : "");
      sb.append(String.format("<tr><td>%s</td><td>%s</td><td align=right>%d</td><td align=right>%,d / %,d</td><td>%s</td></tr>",
        name, titleCase(t.getTileType().name()), t.getInfrastructureLevel(), t.getPopulation().getPopulation(),
        Infrastructure.popCap(t.getInfrastructureLevel()), mostly));
    }
    sb.append("</table>");

    // Everyone's jobs
    sb.append("<h3>Jobs</h3><table>");
    for (Occupation o : Occupation.values())
    {
      int n = g.countOf(o);
      if (n > 0) row(sb, titleCase(o.name()), String.format("%,d", n));
    }
    sb.append("</table>");

    sb.append("<h3>Stockpile (shared)</h3>");
    appendResources(sb, tile);
    appendMarket(sb, tile);
    appendTrade(sb, tile);
  }

  // SITE view: how good this tile would be for a new settlement
  private void appendSite(StringBuilder sb, Tile tile)
  {
    SiteScore s = SiteScore.evaluate(tm, selected);
    sb.append("<table>");
    row(sb, "Site score", s.valid ? String.format("<b>%.2f</b> / 1.00", s.total) : "<b>Can't settle here</b>");
    if (!s.valid)
    {
      row(sb, "Why", escape(s.reason));
    }
    row(sb, "Danger", String.format("%.2f%% chance per traveller to die entering", 100 * tm.getHazard(selected)));
    if (s.nearest_settlement != null)
    {
      row(sb, "Nearest settlement", String.format("%s, %.1f tiles", s.nearest_settlement, s.nearest_distance));
    }
    sb.append("</table>");

    sb.append("<h3>Score breakdown</h3>");
    sb.append("<p style='color:#666666'>Judged on the 5&times;5 km area around the tile</p>");
    sb.append("<table><tr><td><b>Part</b></td><td align='right'><b>Score</b></td>")
      .append("<td align='right'><b>Weight</b></td><td align='right'><b>Adds</b></td></tr>");
    siteRow(sb, "Food", s.food, SiteScore.FOOD_WEIGHT, s.valid);
    siteRow(sb, "Water", s.water, SiteScore.WATER_WEIGHT, s.valid);
    siteRow(sb, "Materials", s.materials, SiteScore.MATERIALS_WEIGHT, s.valid);
    siteRow(sb, "Spacing", s.spacing, SiteScore.SPACING_WEIGHT, s.valid);
    siteRow(sb, "Safety", s.safety, SiteScore.SAFETY_WEIGHT, s.valid);
    siteRow(sb, "Trade (later)", s.trade, SiteScore.TRADE_WEIGHT, s.valid);
    sb.append("</table>");
  }

  private static void siteRow(StringBuilder sb, String label, double score, double weight, boolean valid)
  {
    sb.append("<tr><td style='color:#555555'>").append(label).append("</td>")
      .append("<td align='right'>").append(String.format("%.2f", score)).append("</td>")
      .append("<td align='right'>").append(String.format("%.0f%%", weight * 100)).append("</td>")
      .append("<td align='right'>").append(valid ? String.format("%.2f", score * weight) : "-").append("</td></tr>");
  }

  // Projects, training and production orders at the selected tile
  private void appendProjects(StringBuilder sb, Coordinate home)
  {
    for (Project p : tm.getProjects())
    {
      if (p.getHome() != home) continue;
      boolean building = p.getKind() == Project.Kind.INFRASTRUCTURE;
      // Finished construction isn't worth repeating; only the latest shows
      if (building && !p.isActive() && p != latestConstruction(home)) continue;
      // In the Settlements view, only what's going on now
      if (map == MapType.SETTLEMENT && !p.isActive()) continue;
      sb.append("<h3>").append(p.getName()).append(building ? ": build up to infrastructure " + p.target_level
                                                              : ": expedition").append("</h3>");
      String status = titleCase(p.getStatus().name());
      if (p.getStatus() == Project.Status.READY && !p.getAutoLaunch())
      {
        status += " &mdash; run <i>" + EVENT_LAUNCH + "</i> to send it";
      }
      if (p.getStatus() == Project.Status.LAUNCHED && p.getExpedition() != null)
      {
        status += " as expedition #" + p.getExpedition().getId();
      }
      sb.append("<p>").append(status).append(", ").append(p.getWeeksPreparing())
        .append(building ? " weeks so far</p>" : " weeks preparing</p>");
      if (p.isActive())
      {
        sb.append("<table>");
        for (String line : p.getReport())
        {
          String color = line.startsWith("BLOCKED") ? "#c62828" : "#000000";
          sb.append("<tr><td style='color:").append(color).append("'>").append(escape(line)).append("</td></tr>");
        }
        sb.append("</table>");
      }
    }
    Tile tile = tm.getTile(home);
    if (!tile.getTraining().isEmpty())
    {
      sb.append("<h3>Training</h3><table>");
      for (Training.Batch b : tile.getTraining())
      {
        sb.append("<tr><td>").append(escape(b.toString())).append("</td></tr>");
      }
      sb.append("</table>");
    }
  }

  // Any expedition currently on, or that started from, the selected tile
  private void appendExpeditions(StringBuilder sb)
  {
    boolean header = false;
    for (Expedition e : tm.getExpeditions())
    {
      boolean here = e.isActive() && e.getPosition() == selected;
      boolean from_here = e.getHome() == selected;
      if (!here && !from_here) continue;
      if (!header)
      {
        sb.append("<h3>Expeditions</h3><table>");
        header = true;
      }
      String status = titleCase(e.getStatus().name());
      if (e.getStatus() == Expedition.Status.SETTLED) status += " at " + e.getFounded();
      if (e.isActive()) status += String.format(", at %s, aiming for %.2f+", e.getPosition(), e.getAspiration());
      row(sb, "#" + e.getId(), String.format("%s<br>%d of %d alive, %d bread, %d weeks out%s",
        status, e.getMembers().getPopulation(), e.getStartingMembers(), e.getBread(), e.getWeeksOut(),
        e.isStarving() ? ", <span style='color:#c62828'>starving</span>" : ""));
    }
    if (header)
    {
      sb.append("</table>");
    }
  }

  // GEOGRAPHIC view: the land itself, travel, and what can be harvested
  private void appendGeography(StringBuilder sb, Tile tile)
  {
    int inf = tile.getInfrastructureLevel();
    sb.append("<table>");
    row(sb, "Terrain", titleCase(tile.getTileType().name()));
    row(sb, "Size", Tile.tile_size + " km &times; " + Tile.tile_size + " km");
    row(sb, "Time to cross", tile.getTileType() == Tile.TileType.SEA
      ? "Impassable on foot" : String.format("%.1f min", tile.getTravelTime()));
    row(sb, "Road use", String.format("%,.0f", tile.getRoadUse()));
    row(sb, "Infrastructure", inf + " / " + Tile.max_infrastructure);
    row(sb, "Work output", String.format("&times;%.2f", OccupationManager.productionFactor(inf)));
    row(sb, "Population cap", String.format("%,d people", Infrastructure.popCap(inf)));
    row(sb, "Upkeep", upkeepText(inf));
    if (tile.getDisrepair() > 0.0)
    {
      row(sb, "Disrepair", String.format("%.1f of %.0f weeks unpaid", tile.getDisrepair(), Infrastructure.DISREPAIR_WEEKS));
    }
    if (tile.getFieldCapacity() > 0)
    {
      row(sb, "Fields cleared", String.format("%.1f of %d", tile.getFields(), tile.getFieldCapacity()));
    }
    if (tile.getGameCapacity() > 0)
    {
      row(sb, "Wild game", String.format("%,.0f of %,d meat", tile.getGame(), tile.getGameCapacity()));
    }
    sb.append("</table>");

    // Primary resources this terrain allows
    sb.append("<h3>Can be harvested here</h3>");
    ArrayList<String> harvestable = new ArrayList<String>();
    for (Resource r : Resource.values())
    {
      Map<Tile.TileType, Boolean> valid = Tile.valid_resource_tiles.get(r);
      if (valid != null && valid.get(tile.getTileType()) != null)
      {
        harvestable.add(resourceName(r));
      }
    }
    sb.append(harvestable.isEmpty() ? "<p>Nothing</p>" : "<p>" + String.join(", ", harvestable) + "</p>");

    // Cost of the next infrastructure level
    sb.append("<h3>Next infrastructure level</h3>");
    Map<Resource, Integer> recipe = Infrastructure.materials(inf + 1);
    if (inf >= Infrastructure.MAX_LEVEL)
    {
      sb.append("<p>Already at the top level</p>");
    }
    else
    {
      sb.append("<table><tr><td><b>Needs</b></td><td align='right'><b>Have</b></td><td align='right'><b>Need</b></td></tr>");
      for (Resource r : Resource.values())
      {
        if (recipe.get(r) == null) continue;
        int have = tile.getResourceQuantity(r);
        int need = recipe.get(r);
        String color = have >= need ? "#2e7d32" : "#c62828";
        sb.append("<tr><td>").append(resourceName(r)).append("</td>")
          .append("<td align='right' style='color:").append(color).append("'>").append(String.format("%,d", have)).append("</td>")
          .append("<td align='right'>").append(String.format("%,d", need)).append("</td></tr>");
      }
      sb.append("<tr><td>Labor</td><td></td><td align='right'>")
        .append(String.format("%,d worker-weeks", Infrastructure.labor(inf + 1))).append("</td></tr>");
      sb.append("</table>");
      java.util.List<Coordinate> blockers = Infrastructure.ringBlockers(tm, selected, inf + 1);
      sb.append("<p>").append(blockers.isEmpty()
        ? "Neighbours are built up enough"
        : "<span style='color:#c62828'>Needs these neighbours at infrastructure " + inf + " first: "
          + blockers + "</span>").append("</p>");
      sb.append("<p>Builds by itself: ").append(tile.getAutoUpgrade() ? "yes" : "no").append("</p>");
    }

    // Neighboring terrain
    sb.append("<h3>Neighbors</h3><table>");
    neighborRow(sb, "North", selected.x, selected.y - 1);
    neighborRow(sb, "South", selected.x, selected.y + 1);
    neighborRow(sb, "East", selected.x + 1, selected.y);
    neighborRow(sb, "West", selected.x - 1, selected.y);
    sb.append("</table>");
  }

  // STATE view: who governs the tile and the policy in effect
  private void appendState(StringBuilder sb, Tile tile)
  {
    State realm = tm.getState(selected);
    if (realm != null && !realm.getMembers().isEmpty())
    {
      appendRealm(sb, realm, tile.getSettlement());
      return;
    }
    if (realm == null && tile.getSettlement() != null)
    {
      sb.append("<p>").append(escape(tile.getSettlement().getName()))
        .append(" is independent: no state rules it.</p>");
    }
    State owner = tm.getState(selected);
    Policy policy = owner == null ? tile.getPolicy() : owner.getPolicy();
    sb.append("<table>");
    if (owner == null)
    {
      row(sb, "Owner", "Unclaimed");
      row(sb, "Policy", "Tile governs itself");
    }
    else
    {
      row(sb, "Owner", swatch(owner.getColor()) + " " + escape(stateName(owner)));
      row(sb, "Type", titleCase(owner.getType().name()));
      row(sb, "Policy", "Set by the state");
    }
    row(sb, "Tax rate", String.format("%.0f%%", policy.getTaxRate() * 100));
    row(sb, "Changes jobs itself", policy.getLockOccupation() && policy.hasState() ? "No (state decides)" : "Yes");
    row(sb, "Posts demands", policy.getGenerateDemands() ? "Yes" : "No");
    sb.append("</table>");

    // Demands posted (e.g. for food). Totals per resource.
    sb.append("<h3>Demands posted</h3>");
    Map<Resource, Integer> totals = new EnumMap<Resource, Integer>(Resource.class);
    int count = 0;
    for (Demand d : policy.getDemands())
    {
      totals.merge(d.getResource(), d.getDemand(), Integer::sum);
      count++;
    }
    if (count == 0)
    {
      sb.append("<p>None</p>");
    }
    else
    {
      sb.append("<p>").append(count).append(" demands, totalling:</p><table>");
      for (Map.Entry<Resource, Integer> entry : totals.entrySet())
      {
        row(sb, resourceName(entry.getKey()), String.format("%,d", entry.getValue()));
      }
      sb.append("</table>");
    }

    // Occupations the policy allows to be retrained (e.g. into farmers)
    sb.append("<h3>May be retrained</h3>");
    LinkedHashSet<String> from = new LinkedHashSet<String>();
    for (Occupation o : policy.getOccFrom())
    {
      from.add(titleCase(o.name()));
    }
    sb.append(from.isEmpty() ? "<p>Nobody</p>" : "<p>" + String.join(", ", from) + "</p>");
  }

  // POPULATION view: who lives here and whether they can be fed
  private void appendPopulation(StringBuilder sb, Tile tile)
  {
    Population pop = tile.getPopulation();
    int total = pop.getPopulation();
    long map_total = 0;
    for (int x = 0; x < width; x++)
    {
      for (int y = 0; y < height; y++)
      {
        map_total += tm.getTile(x, y).getPopulation().getPopulation();
      }
    }
    int bread = tile.getResourceQuantity(Resource.BREAD);
    Demographics d = pop.getDemographics();
    int adult_men = d.count(Demographics.MALE, Demographics.ADULT_AGE, Demographics.MAX_AGE);
    int adult_women = d.count(Demographics.FEMALE, Demographics.ADULT_AGE, Demographics.MAX_AGE);
    sb.append("<table>");
    row(sb, "Population", String.format("%,d", total));
    row(sb, "Adults", String.format("%,d (%,d men, %,d women)", pop.getAdultCount(), adult_men, adult_women));
    row(sb, "Children", String.format("%,d (under %d)", pop.getChildCount(), Demographics.ADULT_AGE));
    row(sb, "Share of map", map_total > 0 ? String.format("%.1f%%", 100.0 * total / map_total) : "-");
    row(sb, "Bread", String.format("%,d", bread));
    row(sb, "Meat", String.format("%,d", tile.getResourceQuantity(Resource.MEAT)));
    row(sb, "Wheat", String.format("%,d", tile.getResourceQuantity(Resource.WHEAT)));
    if (tile.getFieldCapacity() > 0)
    {
      row(sb, "Fields cleared", String.format("%.1f of %d (%d farmers)", tile.getFields(), tile.getFieldCapacity(),
        pop.queryNumOfOccupation(Occupation.FARMER)));
    }
    if (pop.queryNumOfOccupation(Occupation.HUNTER) > 0 || tile.getHuntYield() > 0)
    {
      row(sb, "Hunting", String.format("%.1f meat per hunter a week", tile.getHuntYield()));
    }
    // Everyone eats one BREAD a day
    row(sb, "Food lasts", total > 0 ? String.format("%,d weeks (before spoiling)", Food.total(tile) / pop.getBreadNeededPerWeek()) : "-");
    sb.append("</table>");

    if (total == 0)
    {
      sb.append("<p>Nobody lives here.</p>");
      return;
    }

    // Each creature profile, largest first
    ArrayList<Map.Entry<Creature, Integer>> profiles =
      new ArrayList<Map.Entry<Creature, Integer>>(pop.getCreatureList().entrySet());
    profiles.sort((a, b) -> b.getValue() - a.getValue());
    sb.append("<h3>Who lives here</h3>");
    sb.append("<table><tr><td><b>Occupation</b></td><td><b>Race</b></td>")
      .append("<td align='right'><b>Count</b></td><td align='right'><b>Wealth each</b></td></tr>");
    for (Map.Entry<Creature, Integer> entry : profiles)
    {
      Creature c = entry.getKey();
      sb.append("<tr><td>").append(titleCase(c.getOccupation().name())).append("</td>")
        .append("<td>").append(titleCase(c.getRace().name())).append("</td>")
        .append("<td align='right'>").append(String.format("%,d", entry.getValue())).append("</td>")
        .append("<td align='right'>").append(String.format("%.2f", c.getWealth())).append("</td></tr>");
    }
    sb.append("</table>");

    // Children by the trade they'll follow when they grow up
    Map<Occupation, Integer> future = d.childrenByFutureOccupation();
    if (!future.isEmpty())
    {
      sb.append("<h3>Children will become</h3><p>");
      ArrayList<String> parts = new ArrayList<String>();
      for (Map.Entry<Occupation, Integer> f : future.entrySet())
      {
        parts.add(f.getValue() + " " + titleCase(f.getKey().name()));
      }
      sb.append(String.join(", ", parts)).append("</p>");
    }

    // Ages by bracket
    sb.append("<h3>Ages</h3><table><tr><td><b>Age</b></td><td align='right'><b>Male</b></td>")
      .append("<td align='right'><b>Female</b></td></tr>");
    for (int b = 0; b < Demographics.BRACKET_START.length; b++)
    {
      int from = Demographics.BRACKET_START[b];
      int to = b + 1 < Demographics.BRACKET_START.length ? Demographics.BRACKET_START[b + 1] - 1 : Demographics.MAX_AGE;
      int m = d.count(Demographics.MALE, from, to);
      int f = d.count(Demographics.FEMALE, from, to);
      if (m + f == 0) continue;
      sb.append("<tr><td>").append(from).append(b + 1 < Demographics.BRACKET_START.length ? "-" + to : "+")
        .append("</td><td align='right'>").append(m).append("</td><td align='right'>").append(f).append("</td></tr>");
    }
    sb.append("</table>");
  }

  // Non-zero resources on the tile as a table
  private void appendResources(StringBuilder sb, Tile tile)
  {
    boolean any = false;
    sb.append("<table>");
    for (Resource r : Resource.values())
    {
      int q = tile.getResourceQuantity(r);
      if (q != 0)
      {
        row(sb, resourceName(r), String.format("%,d", q));
        any = true;
      }
    }
    sb.append("</table>");
    if (!any)
    {
      sb.append("<p>Empty</p>");
    }
  }

  private void neighborRow(StringBuilder sb, String label, int x, int y)
  {
    Tile t = tm.getTile(x, y);
    row(sb, label, t == null ? "Edge of map" : titleCase(t.getTileType().name()));
  }

  private static void row(StringBuilder sb, String label, String value)
  {
    sb.append("<tr><td style='color:#555555;padding-right:10px'>").append(label)
      .append("</td><td>").append(value).append("</td></tr>");
  }

  private static String swatch(Color c)
  {
    return String.format("<span style='background-color:#%02x%02x%02x'>&nbsp;&nbsp;&nbsp;&nbsp;</span>",
      c.getRed(), c.getGreen(), c.getBlue());
  }

  private static String stateName(State s)
  {
    String name = s.getName();
    return (name == null || name.isEmpty()) ? "Unnamed " + titleCase(s.getType().name()) : name;
  }

  private String viewName()
  {
    switch (map)
    {
      case GEOGRAPHIC: return "Geography";
      case STATE: return "State";
      case POPULATION: return "Population Density";
      case SITE: return "Settlement Score";
      case SETTLEMENT: return "Settlements";
      case TRADE: return "Trade";
      case ROADS: return "Roads";
      default: return "Default";
    }
  }

  private static String resourceName(Resource r)
  {
    if (r == Resource.CP) return "Copper (CP)";
    return titleCase(r.name());
  }

  // LAW_ENFORCEMENT => Law Enforcement
  private static String titleCase(String s)
  {
    StringBuilder out = new StringBuilder();
    for (String word : s.toLowerCase().split("_"))
    {
      if (word.isEmpty()) continue;
      if (out.length() > 0) out.append(' ');
      out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
    }
    return out.toString();
  }

  private static String escape(String s)
  {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  // A file chooser in the saves folder showing only saves
  private JFileChooser saveChooser()
  {
    java.io.File dir = new java.io.File(SaveGame.FOLDER);
    dir.mkdirs();
    JFileChooser chooser = new JFileChooser(dir);
    chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
      "Pulchra saves (*" + SaveGame.EXTENSION + ")", SaveGame.EXTENSION.substring(1)));
    return chooser;
  }

  // Save the whole world to a file the user picks
  private void saveWorld()
  {
    stopRunning();
    JFileChooser chooser = saveChooser();
    chooser.setSelectedFile(SaveGame.defaultFile().getAbsoluteFile());
    guiLog("Save world pressed (" + Sim.getDateString() + ")");
    if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION)
    {
      guiLog("Save world: cancelled");
      return;
    }
    java.io.File file = chooser.getSelectedFile();
    if (!file.getName().endsWith(SaveGame.EXTENSION))
    {
      file = new java.io.File(file.getPath() + SaveGame.EXTENSION);
    }
    try
    {
      SaveGame.save(tm, map_path, width, height, file);
      guiLog("Saved the world at " + Sim.getDateString() + " to " + file.getAbsolutePath());
    }
    catch (java.io.IOException ex)
    {
      guiLog("Save world FAILED: " + ex);
      JOptionPane.showMessageDialog(frame, "Couldn't save: " + ex.getMessage(), "Save world", JOptionPane.ERROR_MESSAGE);
    }
  }

  // Replace the running world with one loaded from a file the user picks
  private void loadWorld()
  {
    stopRunning();
    JFileChooser chooser = saveChooser();
    guiLog("Load world pressed (" + Sim.getDateString() + ")");
    if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION)
    {
      guiLog("Load world: cancelled");
      return;
    }
    java.io.File file = chooser.getSelectedFile();
    try
    {
      SaveGame.Data d = SaveGame.read(file);
      if (d.width != width || d.height != height)
      {
        String msg = String.format("That save is a %d x %d world (map %s); this window shows a %d x %d map. "
          + "Start Pulchra with that map to load it.", d.width, d.height, d.map_path, width, height);
        guiLog("Load world FAILED: " + msg);
        JOptionPane.showMessageDialog(frame, msg, "Load world", JOptionPane.ERROR_MESSAGE);
        return;
      }
      tm = SaveGame.restore(d);
      selected = null;
      last_printed_details = "";
      // The event log panel shows the loaded world's history instead
      log_area.setText("");
      log_lines_shown = 0;
      guiLog("Loaded the world saved " + d.saved_at + " from " + file.getAbsolutePath() + ": now " + Sim.getDateString());
      printMap();
    }
    catch (Exception ex)
    {
      guiLog("Load world FAILED: " + ex);
      JOptionPane.showMessageDialog(frame, "Couldn't load: " + ex.getMessage(), "Load world", JOptionPane.ERROR_MESSAGE);
    }
  }

  // Start advancing a week at a time: 'weeks' weeks, or until stopped if -1
  private void startRunning(int weeks)
  {
    weeks_remaining = weeks;
    run_timer.setDelay(speed_delays[speed_box.getSelectedIndex()]);
    run_timer.start();
    start_button.setText("Stop");
  }

  private void stopRunning()
  {
    run_timer.stop();
    weeks_remaining = -1;
    start_button.setText("Start");
  }

  // One tick of running automatically
  private void runOneWeek()
  {
    tm.update();
    printMapQuietly();
    if (weeks_remaining > 0)
    {
      weeks_remaining--;
      if (weeks_remaining == 0)
      {
        guiLog("Finished running (" + Sim.getDateString() + ")");
        stopRunning();
      }
    }
  }

  public void actionPerformed(ActionEvent e)
  {
    String command = e.getActionCommand();
    if ("Update".equals(command))
    {
      guiLog("Update pressed (" + Sim.getDateString() + ")");
    }
    switch (command)
    {
      case "Update":
        tm.update();
        printMapQuietly();
        break;
      case "REFRESH":
        printMap();
        break;
      default:
        break;
    }
  }

  private class PanelListener extends MouseAdapter
  {
    // NOTE - mousePressed rather than mouseClicked, which is skipped if the
    //  mouse moves even slightly between press and release.
    @Override
    public void mousePressed(MouseEvent event)
    {
      int scale = tileSize();
      int x = event.getX() / scale;
      int y = event.getY() / scale;
      // Trade view: a cart or route under the click comes before the tile
      if (map == MapType.TRADE && pickTrade(event.getX(), event.getY()))
      {
        guiLog(picked_cart != null ? "Clicked a cart from " + picked_cart.from + " to " + picked_cart.to
                                   : "Clicked the trade route from " + picked_route[0] + " to " + picked_route[1]);
        printMap();
        return;
      }
      picked_cart = null;
      picked_route = null;
      if (tm.getTile(x, y) != null)
      {
        guiLog("Clicked tile (" + x + "," + y + ") in the " + viewName() + " view");
        selected = tm.getCoordinate(x, y);
        printMap();
      }
      else
      {
        guiLog("Clicked outside the map at pixel (" + event.getX() + "," + event.getY() + ")");
      }
    }
  }

  // Copy everything printed (System.out and System.err) into a new
  //  time-stamped file in logs/ as well as the console
  private static void startRunLog()
  {
    try
    {
      java.io.File dir = new java.io.File("logs");
      dir.mkdirs();
      String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
      java.io.File file = new java.io.File(dir, "run_" + stamp + ".log");
      java.io.PrintStream log = new java.io.PrintStream(new java.io.FileOutputStream(file), true, "UTF-8");
      System.setOut(new java.io.PrintStream(new Sim.HeaderedStream(new TeeStream(System.out, log)), true));
      System.setErr(new java.io.PrintStream(new TeeStream(System.err, log), true));
      System.out.println("Log file: " + file.getAbsolutePath());
    }
    catch (java.io.IOException e)
    {
      System.out.println("WARNING - Couldn't create a log file in logs/: " + e);
    }
  }

  // Writes everything to two streams
  private static class TeeStream extends java.io.OutputStream
  {
    private final java.io.OutputStream a;
    private final java.io.OutputStream b;

    TeeStream(java.io.OutputStream a, java.io.OutputStream b)
    {
      this.a = a;
      this.b = b;
    }

    @Override
    public void write(int c) throws java.io.IOException
    {
      a.write(c);
      b.write(c);
    }

    @Override
    public void write(byte[] buf, int off, int len) throws java.io.IOException
    {
      a.write(buf, off, len);
      b.write(buf, off, len);
    }

    @Override
    public void flush() throws java.io.IOException
    {
      a.flush();
      b.flush();
    }
  }

  public static void main(String[] args)
  {
    startRunLog();
    // Same seed every run, so a run can be repeated (see Sim.DEFAULT_SEED)
    Sim.setSeed(Sim.DEFAULT_SEED);
    System.out.println("Started " + new Date() + ", random seed " + Sim.getSeed());

    // Optional first argument: path to the map image to use
    Panel mother_panel = args.length > 0 ? new Panel(args[0]) : new Panel();
    SwingUtilities.invokeLater(() -> mother_panel.buildUI());
    // NOTE - The program now runs until the window is closed (it used to shut
    //  itself down after a fixed time).
  }
}
