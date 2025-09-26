// lox/RainDecayTest.java
package lox;

public class RainDecayTest {
  public static void main(String[] args) {
    // Usage:
    //   1) No args  -> demo [10,10,10,10,10,0,0,0,0,0,0]
    //   2) One arg  -> single pulse, e.g. "12" == [12,0,0,...] (11 days)
    //   3) Many args -> explicit per-day rains, e.g. "10 8 0 4 0 0 0 0 0 0 0"
    double[] rain;
    if (args.length == 0) {
      rain = new double[]{10,10,10,10,10,0,0,0,0,0,0};
    } else if (args.length == 1) {
      int days = 11;
      rain = new double[days];
      rain[0] = Double.parseDouble(args[0]);
    } else {
      rain = new double[args.length];
      for (int i = 0; i < args.length; i++) rain[i] = Double.parseDouble(args[i]);
    }

    final int D = 10;
    double[] hist = new double[D];

    // Build normalized weights W[k] = (D - k)/D, sum to 1
    double[] W = new double[D];
    double sum = 0.0;
    for (int k = 0; k < D; k++) { W[k] = (double)(D - k)/D; sum += W[k]; }
    for (int k = 0; k < D; k++) W[k] /= sum;

    // Print header
    System.out.printf("%-6s | %-7s | %-11s%n", "Day", "Rain", "Outflow");
    System.out.println("-------------------------------");

    for (int t = 0; t < rain.length; t++) {
      // shift history right
      if (D - 1 >= 0) System.arraycopy(hist, 0, hist, 1, D - 1);
      hist[0] = rain[t];

      // decayed outflow = dot(W, last 10 rains)
      double y = 0.0;
      for (int k = 0; k < D; k++) y += W[k] * hist[k];

      System.out.printf("%-6d | %-7.1f | %-11.3f%n", t+1, rain[t], y);
    }

    // Totals row (optional)
    double rainSum = 0.0, outSum = 0.0;
    for (double r : rain) rainSum += r;
    // approximate total outflow over printed window
    hist = new double[D];
    for (int t = 0; t < rain.length; t++) {
      if (D - 1 >= 0) System.arraycopy(hist, 0, hist, 1, D - 1);
      hist[0] = rain[t];
      double y=0.0; for (int k=0;k<D;k++) y+=W[k]*hist[k];
      outSum += y;
    }
    System.out.println("-------------------------------");
    System.out.printf("%-6s | %-7.1f | %-11.3f%n", "Total", rainSum, outSum);
  }
}