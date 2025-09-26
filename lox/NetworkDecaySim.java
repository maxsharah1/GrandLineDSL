package lox;

import java.nio.file.*;
import java.nio.charset.Charset;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a tiny river-DSL, builds a DAG, and prints per-day outflow for each river
 * using a 10-day normalized decay kernel (same as RainDecayTest).
 *
 * Usage:
 *   java -cp bin lox.NetworkDecaySim route.lox
 *   # or: java -cp bin lox.NetworkDecaySim --inline "<program text>"
 */
public class NetworkDecaySim {

  // ---------- Parsing ----------
  private static final Pattern RAIN_RE =
      Pattern.compile("(?s)\\brain\\s*<-\\s*\\[([^\\]]*)]\\s*;");

  private static final Pattern EDGE_RE =
      Pattern.compile("\\b([A-Za-z_][A-Za-z0-9_]*)\\s*<-\\s*\\(([^)]*)\\)\\s*;");

  static class River {
    final String name;
    final List<String> parents = new ArrayList<>();
    River(String n) { this.name = n; }
  }

  static class Model {
    double[] rain;
    Map<String, River> rivers = new LinkedHashMap<>(); // preserve insertion order
    Set<String> allNames() { return rivers.keySet(); }
  }

  private static Model parseProgram(String src) {
    Model m = new Model();

    // Rainfall sequence
    Matcher rm = RAIN_RE.matcher(src);
    if (!rm.find()) throw new IllegalArgumentException("Missing rainfall list: `rain <- [..];`");
    String nums = rm.group(1).trim();
    if (nums.isEmpty()) throw new IllegalArgumentException("Rainfall list is empty.");
    String[] parts = nums.split("[,\\s]+");
    m.rain = new double[parts.length];
    for (int i = 0; i < parts.length; i++) m.rain[i] = Double.parseDouble(parts[i]);

    // River definitions
    Matcher em = EDGE_RE.matcher(src);
    while (em.find()) {
      String name = em.group(1).trim();
      String inside = em.group(2).trim();
      River r = m.rivers.computeIfAbsent(name, River::new);
      if (!inside.isEmpty()) {
        String[] toks = inside.split("\\+");
        for (String t : toks) {
          String p = t.trim();
          if (!p.isEmpty()) {
            r.parents.add(p);
            m.rivers.computeIfAbsent(p, River::new); // ensure node exists
          }
        }
      }
    }

    if (m.rivers.isEmpty()) throw new IllegalArgumentException("No river definitions found.");
    return m;
  }

  // ---------- Topological order ----------
  private static List<String> topoOrder(Model m) {
    // edges: parent -> child (because child lists parents)
    Map<String, Integer> indeg = new HashMap<>();
    Map<String, List<String>> adj = new HashMap<>();
    for (String v : m.allNames()) {
      indeg.putIfAbsent(v, 0);
      adj.putIfAbsent(v, new ArrayList<>());
    }
    for (River r : m.rivers.values()) {
      for (String p : r.parents) {
        adj.get(p).add(r.name);
        indeg.put(r.name, indeg.getOrDefault(r.name, 0) + 1);
      }
    }
    ArrayDeque<String> q = new ArrayDeque<>();
    for (var e : indeg.entrySet()) if (e.getValue() == 0) q.add(e.getKey());
    List<String> order = new ArrayList<>();
    while (!q.isEmpty()) {
      String u = q.removeFirst();
      order.add(u);
      for (String v : adj.get(u)) {
        indeg.put(v, indeg.get(v) - 1);
        if (indeg.get(v) == 0) q.add(v);
      }
    }
    if (order.size() != m.rivers.size())
      throw new IllegalStateException("Cycle detected in river graph.");
    return order;
  }

  // ---------- Decay kernel (10-day) ----------
  private static double[] kernel10() {
    int D = 10;
    double[] w = new double[D];
    double sum = 0.0;
    for (int k = 0; k < D; k++) { w[k] = (double)(D - k) / D; sum += w[k]; }
    for (int k = 0; k < D; k++) w[k] /= sum;
    return w;
  }

  // Convolution at day t: dot(w, hist[0..D-1]) with hist[0] = newest value
  private static double convolve(double[] w, double[] hist) {
    double y = 0.0;
    for (int k = 0; k < w.length; k++) y += w[k] * hist[k];
    return y;
  }

  // ---------- Simulation ----------
  static class Series {
    final double[] rain;     // local rain applied (only for leaves)
    final double[] inflow;   // sum of parents' outflows
    final double[] outflow;  // decayed output
    Series(int T) { rain = new double[T]; inflow = new double[T]; outflow = new double[T]; }
  }

  private static Map<String, Series> simulate(Model m) {
    int T = m.rain.length;
    double[] w = kernel10();

    // Determine leaves (no parents) = get local rainfall each day
    Set<String> leaves = new HashSet<>();
    for (var e : m.rivers.entrySet()) if (e.getValue().parents.isEmpty()) leaves.add(e.getKey());

    // prep series + per-river 10-day histories for input(t)
    Map<String, Series> data = new LinkedHashMap<>();
    Map<String, double[]> hist = new HashMap<>();
    for (String name : m.allNames()) {
      data.put(name, new Series(T));
      hist.put(name, new double[w.length]);
    }

    List<String> order = topoOrder(m);

    for (int t = 0; t < T; t++) {
      // 1) compute inflows from parents (use same-day outflows, so iterate topo order)
      for (String rName : order) {
        River r = m.rivers.get(rName);
        Series s = data.get(rName);

        // parents' outflow sum at t
        double inflow = 0.0;
        for (String p : r.parents) inflow += data.get(p).outflow[t == 0 ? 0 : t]; // t-index is safe; outflow default 0 for t==0

        s.inflow[t] = inflow;
        s.rain[t]   = leaves.contains(rName) ? m.rain[t] : 0.0;

        // 2) form input = local rain + inflow; shift history; compute outflow by decay
        double input = s.rain[t] + s.inflow[t];
        double[] h = hist.get(rName);
        if (w.length - 1 >= 0) System.arraycopy(h, 0, h, 1, w.length - 1);
        h[0] = input;

        s.outflow[t] = convolve(w, h);
      }
    }
    return data;
  }

  // ---------- Pretty print ----------
  private static void printAll(Model m, Map<String, Series> data) {
    int T = m.rain.length;

    // Overview header (all outflows per day)
    List<String> names = new ArrayList<>(data.keySet());
    System.out.print(String.format("%-6s | %-7s", "Day", "Rain"));
    for (String n : names) System.out.print(String.format(" | %-12s", n));
    System.out.println();
    int width = 6 + 3 + 7 + names.size() * (3 + 12);
    System.out.println("-".repeat(Math.max(10, width)));

    for (int t = 0; t < T; t++) {
      System.out.printf("%-6d | %-7.1f", t+1, m.rain[t]);
      for (String n : names) System.out.printf(" | %-12.3f", data.get(n).outflow[t]);
      System.out.println();
    }
    System.out.println("-".repeat(Math.max(10, width)));

    // Per-river details (optional): show Rain/Inflow/Outflow per day
    for (String n : names) {
      Series s = data.get(n);
      System.out.println("\n[" + n + "]");
      System.out.printf("%-6s | %-7s | %-10s | %-10s%n", "Day", "Rain", "Inflow", "Outflow");
      System.out.println("-------------------------------------------");
      for (int t = 0; t < T; t++) {
        System.out.printf("%-6d | %-7.1f | %-10.3f | %-10.3f%n",
            t+1, s.rain[t], s.inflow[t], s.outflow[t]);
      }
    }
  }

  // ---------- Main ----------
  public static void main(String[] args) throws Exception {
    String src;
    if (args.length >= 2 && "--inline".equals(args[0])) {
      src = args[1];
    } else if (args.length == 1) {
      src = Files.readString(Path.of(args[0]), Charset.defaultCharset());
    } else {
      System.err.println("Usage: java -cp bin lox.NetworkDecaySim <program.lox>");
      System.err.println("   or: java -cp bin lox.NetworkDecaySim --inline \"program text\"");
      System.exit(64);
      return;
    }

    Model m = parseProgram(src);
    Map<String, Series> data = simulate(m);
    printAll(m, data);
  }
}