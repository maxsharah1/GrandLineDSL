package lox;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public class GrandLineMain {
  public static void main(String[] args) throws IOException {
    if (args.length < 1 || args.length > 3) {
      System.err.println("Usage: grandline <file.lox> [--simulate R]");
      System.exit(64);
    }
    String file = args[0];
    Double rainfall = null;
    if (args.length == 3 && "--simulate".equals(args[1])) {
      rainfall = Double.parseDouble(args[2]);
    }

    String source = Files.readString(Paths.get(file), Charset.defaultCharset());
    Scanner scanner = new Scanner(source);
    var tokens = scanner.scanTokens();

    GrandLineParser parser = new GrandLineParser(tokens);
    Expr expr = parser.parse();
    if (Lox.hadError || expr == null) System.exit(65);

    if (rainfall == null) {
      // AST print (assignment minimum)
      System.out.println(new AstPrinter().print(expr));
    } else {
      // Simple simulation add-on
      double[] days = new FlowSim().eval(expr, rainfall);
      for (int d = 0; d < days.length; d++) {
        System.out.printf("Day %d: %.3f L/s%n", d+1, days[d]);
      }
      double total = 0; for (double v : days) total += v;
      System.out.printf("Total over 10 days: %.3f L\n", total);
    }
  }
}