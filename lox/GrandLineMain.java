package lox;

import java.nio.file.*;
import java.nio.charset.Charset;
import java.util.*;
import static lox.TokenType.*;

public class GrandLineMain {
  public static void main(String[] args) throws Exception {
    if (args.length != 1) {
      System.err.println("Usage: GrandLineMain <program.lox>");
      System.exit(64);
    }
    String source = Files.readString(Path.of(args[0]), Charset.defaultCharset());

    // 1) scan + parse (program)
    Scanner scanner = new Scanner(source);
    List<Token> tokens = scanner.scanTokens();

    GrandLineParser parser = new GrandLineParser(tokens);
    List<Expr> program = parser.parseProgram();
    if (Lox.hadError || program == null)
      System.exit(65);

    // 2) extract rainfall + build upstream map: island -> set of upstream names
    double[] rain = null;
    Map<String, Set<String>> upstreams = new LinkedHashMap<>();
    Set<String> rainyIslands = new LinkedHashSet<>();
    Map<String, Double> areaKm2 = new LinkedHashMap<>(); // <River> -> area in km^2

    for (Expr ex : program) {
      if (!(ex instanceof Expr.Assign))
        continue;
      Expr.Assign as = (Expr.Assign) ex;
      String name = as.name.lexeme;
      // Capture <River>_area <- <number>;
      if (name.endsWith("_area")) {
        if (as.value instanceof Expr.Literal && ((Expr.Literal) as.value).value instanceof Double) {
          String river = name.substring(0, name.length() - "_area".length());
          areaKm2.put(river, (Double) ((Expr.Literal) as.value).value);
        } else {
          System.err.println("Area must be a number: " + name + " <- <number>;");
          System.exit(65);
        }
        continue;
      }
      if (name.equalsIgnoreCase("rain")) {
        if (!(as.value instanceof Expr.Literal) ||
            !(((Expr.Literal) as.value).value instanceof double[])) {
          System.err.println("rain must be assigned an array literal.");
          System.exit(65);
        }
        rain = (double[]) ((Expr.Literal) as.value).value;
        continue;
      }

      Set<String> ups = new LinkedHashSet<>();
      boolean usesRain = collectVarsAndFlagRain(as.value, ups);
      if (usesRain
          || as.value instanceof Expr.Variable && ((Expr.Variable) as.value).name.lexeme.equalsIgnoreCase("rain")) {
        rainyIslands.add(name);
      }
      upstreams.put(name, ups);
    }

    if (rain == null) {
      System.err.println("No rainfall provided. Add: rain <- [n1,n2,...];");
      System.exit(65);
    }

    // 3) build downstream adjacency: from -> [to...]
    Map<String, List<String>> graph = new LinkedHashMap<>();
    Set<String> allIslands = new LinkedHashSet<>(upstreams.keySet());
    for (Set<String> ups : upstreams.values())
      allIslands.addAll(ups);
    for (String s : allIslands)
      graph.put(s, new ArrayList<>());

    for (Map.Entry<String, Set<String>> e : upstreams.entrySet()) {
      String down = e.getKey();
      for (String up : e.getValue()) {
        if (!up.equalsIgnoreCase("rain")) {
          graph.get(up).add(down); // edge up -> down
        }
      }
    }

    // 4) display order (put Elbaf, Sabaody later if present)
    List<String> display = new ArrayList<>(graph.keySet());
    display.sort((a, b) -> {
      if (a.equalsIgnoreCase("Elbaf"))
        return 1;
      if (b.equalsIgnoreCase("Elbaf"))
        return -1;
      if (a.equalsIgnoreCase("Sabaody"))
        return 1;
      if (b.equalsIgnoreCase("Sabaody"))
        return -1;
      return a.compareToIgnoreCase(b);
    });

    // 5) simulate and print
    FlowSim sim = new FlowSim(graph, display, rainyIslands);
    FlowSim.Result res = sim.simulateAll(rain);

    System.out.println("=== VOLUME (current water remaining after today’s release) ===");
    FlowSim.printTableWithRain(display, res.volume, rain, "mm");
    System.out.println();

    System.out.println("=== INFLOW (sum of parent outflows arriving today; 1-day delay) ===");
    FlowSim.printTableWithRain(display, res.inflow, rain, "mm/day");
    System.out.println();

    System.out.println("=== OUTFLOW (released today by 10-day decay) ===");
    FlowSim.printTableWithRain(display, res.outflow, rain, "mm/day");

    // -------- Also print ML / ML/day using areas from the script --------
    // If an area is missing for a river, default to 1 km² and note it.
    boolean missing = false;
    Map<String, double[]> volML = new LinkedHashMap<>();
    Map<String, double[]> inMLd = new LinkedHashMap<>();
    Map<String, double[]> outMLd = new LinkedHashMap<>();
    for (String name : display) {
      double area = areaKm2.getOrDefault(name, 1.0);
      if (!areaKm2.containsKey(name))
        missing = true;
      volML.put(name, scale(res.volume.get(name), area)); // mm * km² => ML
      inMLd.put(name, scale(res.inflow.get(name), area)); // mm/day * km² => ML/day
      outMLd.put(name, scale(res.outflow.get(name), area)); // mm/day * km² => ML/day
    }
    if (missing) {
      System.out.println();
      System.out.println("[note] Some rivers missing *_area; defaulted to 1 km² for ML conversions.");
    }
    System.out.println();
    System.out.println("=== VOLUME (ML) ===");
    FlowSim.printTableWithRain(display, volML, scale(rain, 0.0), "ML"); // rain col not meaningful for volume units
    System.out.println();
    System.out.println("=== INFLOW (ML/day) ===");
    FlowSim.printTableWithRain(display, inMLd, rainToML(rain, areaKm2, display), "ML/day");
    System.out.println();
    System.out.println("=== OUTFLOW (ML/day) ===");
    FlowSim.printTableWithRain(display, outMLd, rainToML(rain, areaKm2, display), "ML/day");
  }

  // collect variable names appearing in an expression tree
  private static boolean collectVarsAndFlagRain(Expr expr, Set<String> out) {
    if (expr instanceof Expr.Variable) {
      String v = ((Expr.Variable) expr).name.lexeme;
      out.add(v);
      return v.equalsIgnoreCase("rain");
    } else if (expr instanceof Expr.Binary) {
      boolean a = collectVarsAndFlagRain(((Expr.Binary) expr).left, out);
      boolean b = collectVarsAndFlagRain(((Expr.Binary) expr).right, out);
      return a || b;
    } else if (expr instanceof Expr.Grouping) {
      return collectVarsAndFlagRain(((Expr.Grouping) expr).expression, out);
    }
    // literals: no variable to record
    return false;
  }

  // --- helpers for unit conversion/printing ---
  private static double[] scale(double[] arr, double k) {
    double[] out = new double[arr.length];
    for (int i = 0; i < arr.length; i++)
      out[i] = arr[i] * k;
    return out;
  }

  // For the rain column when printing ML/day tables, show the rain converted
  // using the FIRST river's area (just to give a sense of scale), or sum across
  // all?
  // Here we show system rainfall converted using the SUM of areas present in
  // 'display',
  // so the rain column reflects total ML/day falling onto the displayed network.
  private static double[] rainToML(double[] rain, Map<String, Double> areaKm2, List<String> display) {
    double totalArea = 0.0;
    for (String n : display)
      totalArea += areaKm2.getOrDefault(n, 1.0);
    double[] out = new double[rain.length];
    for (int i = 0; i < rain.length; i++)
      out[i] = rain[i] * totalArea;
    return out;
  }
}