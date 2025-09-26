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

    for (Expr ex : program) {
      if (!(ex instanceof Expr.Assign))
        continue;
      Expr.Assign as = (Expr.Assign) ex;
      String name = as.name.lexeme;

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
    Map<String, double[]> vol = sim.simulateVolume(rain);
    FlowSim.printTableWithRain(display, vol, rain, "mm/day");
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
}