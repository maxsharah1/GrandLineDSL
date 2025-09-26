package lox;

import java.util.*;

import lox.NetworkDecaySim.Model;
import lox.NetworkDecaySim.River;
import lox.NetworkDecaySim.Series;

public class FlowSim {
  private static final int D = 10;
  private static final double[] W = new double[D];
  static {
    double sum = 0.0;
    for (int k = 0; k < D; k++) {
      W[k] = (double) (D - k) / D; // 1.0 .. 0.1
      sum += W[k];
    }
    for (int k = 0; k < D; k++)
      W[k] /= sum; // normalize so sum=1
  }

  private final Map<String, List<String>> graph;
  private final List<String> islands;
  private final Set<String> rainy;
  private final Map<String, List<String>> parentsOf = new HashMap<>();
  // 10-day input history per island (hist[0] = today, hist[1] = yesterday, …)
  private final Map<String, double[]> history = new HashMap<>();
  // per-island outflows (what we print and route)
  private final Map<String, double[]> out = new HashMap<>();

  public FlowSim(Map<String, List<String>> graph, List<String> displayOrder, Set<String> rainy) {
    this.graph = graph;
    this.islands = displayOrder;
    this.rainy = rainy;
    for (String s : graph.keySet())
      history.put(s, new double[D]);
    for (String child : graph.keySet())
      parentsOf.put(child, new ArrayList<>());
    for (Map.Entry<String, List<String>> e : graph.entrySet()) {
      for (String child : e.getValue())
        parentsOf.get(child).add(e.getKey());
    }
  }

  private static int longestPathEdges(Map<String, List<String>> g) {
    Map<String, Integer> memo = new HashMap<>();
    int best = 0;
    for (String s : g.keySet())
      best = Math.max(best, dfsEdges(s, g, memo, new HashSet<>()));
    return best;
  }

  private static int dfsEdges(String u, Map<String, List<String>> g,
      Map<String, Integer> memo, Set<String> visiting) {
    if (memo.containsKey(u))
      return memo.get(u);
    if (!visiting.add(u))
      return 0; // guard cycles
    int best = 0;
    for (String v : g.getOrDefault(u, Collections.emptyList())) {
      best = Math.max(best, 1 + dfsEdges(v, g, memo, visiting));
    }
    visiting.remove(u);
    memo.put(u, best);
    return best;
  }

  // --- Result container ---
  public static class Result {
    public final Map<String, double[]> outflow;
    public final Map<String, double[]> inflow;
    public final Map<String, double[]> volume;

    Result(Map<String, double[]> outflow, Map<String, double[]> inflow, Map<String, double[]> volume) {
      this.outflow = outflow;
      this.inflow = inflow;
      this.volume = volume;
    }
  }

  // --- One-pass simulation: computes Outflow, Inflow, Volume ---
  public Result simulateAll(double[] rain) {
    final int T = rain.length;
    final int EDGE_DELAY = 1;
    final double[] w = W; // 10-day normalized kernel

    // Per-river: release schedule (future releases), outflow, inflow, volume
    Map<String, double[]> sched = new HashMap<>(); // length = w.length (future buckets)
    Map<String, double[]> out = new LinkedHashMap<>(); // outflow[t]
    Map<String, double[]> in = new LinkedHashMap<>(); // inflow[t] = sum(parent outflow at t-1)
    Map<String, double[]> vol = new LinkedHashMap<>(); // volume[t] after today’s release

    for (String name : graph.keySet()) {
      sched.put(name, new double[w.length]);
      out.put(name, new double[T]);
      in.put(name, new double[T]);
      vol.put(name, new double[T]);
    }

    List<String> order = topoOrder();

    for (int t = 0; t < T; t++) {
      for (String rName : order) {
        double[] s = sched.get(rName);

        // (1) release what was due today, then shift schedule left
        double y = s[0];
        if (w.length > 1)
          System.arraycopy(s, 1, s, 0, w.length - 1);
        s[w.length - 1] = 0.0;

        // (2) inflow from parents (delayed by 1 day)
        double inflowToday = 0.0;
        if (t - EDGE_DELAY >= 0) {
          for (String p : parentsOf.getOrDefault(rName, Collections.emptyList())) {
            inflowToday += out.get(p)[t - EDGE_DELAY];
          }
        }
        in.get(rName)[t] = inflowToday;

        // (3) input = system rain + delayed inflow; schedule future releases
        double input = rain[t] + inflowToday;
        for (int k = 0; k < w.length; k++)
          s[k] += input * w[k];

        // (4) store outflow and current volume (remaining scheduled water)
        out.get(rName)[t] = y;
        double v = 0.0;
        for (double bucket : s)
          v += bucket;
        vol.get(rName)[t] = v;
      }
    }
    return new Result(out, in, vol);
  }

  // Simulate with one shared rainfall array for all islands
  // Main simulation: system-wide rain + 1-day delayed routing
  public Map<String, double[]> simulate(double[] rain) {
    final int T = rain.length;
    final int EDGE_DELAY = 1;
    final double[] w = W; // <-- use the static array, not W()

    Map<String, double[]> out = new LinkedHashMap<>();
    Map<String, double[]> hist = new HashMap<>();

    for (String name : graph.keySet()) {
      out.put(name, new double[T]);
      hist.put(name, new double[w.length]); // newest at index 0
    }

    List<String> order = topoOrder();

    for (int t = 0; t < T; t++) {
      for (String rName : order) {
        // system-wide rain
        double input = rain[t];

        // add delayed inflow from parents
        if (t - EDGE_DELAY >= 0) {
          for (String p : parentsOf.getOrDefault(rName, Collections.emptyList())) {
            input += out.get(p)[t - EDGE_DELAY];
          }
        }

        // shift history and convolve
        double[] h = hist.get(rName);
        if (w.length > 1)
          System.arraycopy(h, 0, h, 1, w.length - 1);
        h[0] = input;

        out.get(rName)[t] = convolve(w, h);
      }
    }
    return out; // name -> outflow[t]
  }

  // Volume series per river using a release schedule that matches the 10-day
  // kernel.
  // Returns: name -> volume[t] (amount queued to leave after today's release)
  public Map<String, double[]> simulateVolume(double[] rain) {
    final int T = rain.length;
    final int EDGE_DELAY = 1;
    final double[] w = W; // 10-day normalized weights

    // Per-river: release schedule (future releases), outflow, volume
    Map<String, double[]> sched = new HashMap<>(); // length = w.length
    Map<String, double[]> out = new LinkedHashMap<>(); // for correctness/parent routing
    Map<String, double[]> vol = new LinkedHashMap<>();

    for (String name : graph.keySet()) {
      sched.put(name, new double[w.length]);
      out.put(name, new double[T]);
      vol.put(name, new double[T]);
    }

    List<String> order = topoOrder();

    for (int t = 0; t < T; t++) {
      for (String rName : order) {
        double[] s = sched.get(rName);

        // (1) Today's outflow is whatever was already scheduled for today.
        double y = s[0];

        // Shift schedule left: buckets move one day closer to release.
        if (w.length > 1)
          System.arraycopy(s, 1, s, 0, w.length - 1);
        s[w.length - 1] = 0.0; // last bucket is now empty

        // (2) Compute today's input = system rain + parents' outflow (delayed by 1
        // day).
        double input = rain[t];
        if (t - EDGE_DELAY >= 0) {
          for (String p : parentsOf.getOrDefault(rName, Collections.emptyList())) {
            input += out.get(p)[t - EDGE_DELAY];
          }
        }

        // (3) Schedule this input into future releases using weights.
        for (int k = 0; k < w.length; k++) {
          s[k] += input * w[k];
        }

        // (4) Store today's outflow and current volume (sum of remaining schedule).
        out.get(rName)[t] = y;
        double v = 0.0;
        for (double bucket : s)
          v += bucket;
        vol.get(rName)[t] = v;
      }
    }

    return vol; // name -> volume[t] after today's release
  }

  private static double convolve(double[] w, double[] hist) {
    double y = 0.0;
    for (int k = 0; k < w.length; k++)
      y += w[k] * hist[k];
    return y;
  }

  // Instance topo order (parents -> children), uses this.graph
  private List<String> topoOrder() {
    Map<String, Integer> indeg = new HashMap<>();
    Map<String, List<String>> adj = new HashMap<>();

    for (String v : graph.keySet()) {
      indeg.put(v, 0);
      adj.put(v, new ArrayList<>(graph.get(v)));
    }
    for (Map.Entry<String, List<String>> e : graph.entrySet()) {
      for (String child : e.getValue()) {
        indeg.put(child, indeg.getOrDefault(child, 0) + 1);
      }
    }

    ArrayDeque<String> q = new ArrayDeque<>();
    for (var e : indeg.entrySet())
      if (e.getValue() == 0)
        q.add(e.getKey());

    List<String> order = new ArrayList<>();
    while (!q.isEmpty()) {
      String u = q.removeFirst();
      order.add(u);
      for (String v : adj.get(u)) {
        indeg.put(v, indeg.get(v) - 1);
        if (indeg.get(v) == 0)
          q.add(v);
      }
    }
    if (order.size() != graph.size())
      throw new IllegalStateException("Cycle detected in river graph.");
    return order;
  }

  public static void printTable(List<String> names, Map<String, double[]> series) {
    int N = 0;
    for (double[] v : series.values())
      N = Math.max(N, v.length);

    System.out.printf("%-6s", "Day");
    for (String n : names)
      System.out.printf(" | %-11s", n);
    System.out.println();
    System.out.println("-".repeat(8 + names.size() * 14));

    for (int t = 0; t < N; t++) {
      System.out.printf("%-6d", t + 1);
      for (String n : names) {
        double[] v = series.get(n);
        double val = (v != null && t < v.length) ? v[t] : 0.0;
        System.out.printf(" | %-11.3f", val);
      }
      System.out.println();
    }

    System.out.println("-".repeat(8 + names.size() * 14));
    System.out.printf("%-6s", "Total");
    for (String n : names) {
      double sum = 0.0;
      for (double x : series.get(n))
        sum += x;
      System.out.printf(" | %-11.3f", sum);
    }
    System.out.println();
  }

  public static void printTableWithRain(
      List<String> names,
      Map<String, double[]> series,
      double[] rain,
      String unit // e.g., "mm/day"
  ) {
    // 1) Determine max length among series and rain
    int N = (rain != null ? rain.length : 0);
    for (double[] v : series.values())
      N = Math.max(N, v.length);

    // 2) Find the last day where any value is non-zero-ish (safe: never indexes
    // past arrays)
    int last = -1;
    double eps = 1e-9;
    for (int t = 0; t < N; t++) {
      boolean any = false;
      if (rain != null && t < rain.length && Math.abs(rain[t]) > eps)
        any = true;
      if (!any) {
        for (String n : names) {
          double[] v = series.get(n);
          double val = (v != null && t < v.length) ? v[t] : 0.0;
          if (Math.abs(val) > eps) {
            any = true;
            break;
          }
        }
      }
      if (any)
        last = t;
    }
    if (last < 0) {
      System.out.println("No rainfall or flows to display.");
      return;
    }

    // 3) Header
    System.out.printf("%-6s | %-11s", "Day", "Rain (" + unit + ")");
    for (String n : names)
      System.out.printf(" | %-11s", n);
    System.out.println();
    System.out.println("-".repeat(8 + (names.size() + 1) * 14));

    // 4) Rows up to 'last'
    for (int t = 0; t <= last; t++) {
      double r = (rain != null && t < rain.length) ? rain[t] : 0.0;
      System.out.printf("%-6d | %-11.3f", t + 1, r);
      for (String n : names) {
        double[] v = series.get(n);
        double val = (v != null && t < v.length) ? v[t] : 0.0;
        System.out.printf(" | %-11.3f", val);
      }
      System.out.println();
    }

    // 5) Totals
    System.out.println("-".repeat(8 + (names.size() + 1) * 14));
    System.out.printf("%-6s | ", "Total");
    double rainSum = 0.0;
    if (rain != null)
      for (double x : rain)
        rainSum += x;
    System.out.printf("%-11.3f", rainSum);
    for (String n : names) {
      double sum = 0.0;
      double[] v = series.get(n);
      if (v != null)
        for (double x : v)
          sum += x;
      System.out.printf(" | %-11.3f", sum);
    }
    System.out.println();
  }
}