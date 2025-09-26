package lox;

import static java.lang.Math.*;
import java.util.Arrays;

class FlowSim implements Expr.Visitor<double[]> {

  // Public entry: evaluate a single expression to a 10-day array. If rainfall provided, scale.
  double[] eval(Expr expr, Double rainfallMm) {
    double[] v = expr.accept(this);
    if (rainfallMm != null) {
      for (int i = 0; i < v.length; i++) v[i] *= rainfallMm;
    }
    return v;
  }

  // ----- visitors -----
  @Override public double[] visitFlowExpr(Expr.Flow e) {
    double mu = (Double)e.mu.literal;         // e.g., day of peak (1..10)
    double sigma = (Double)e.sigma.literal;   // spread parameter
    double mag = (Double)e.magnitude.literal; // total volume that reaches the river in 10 days

    // Build a 10-day, nonnegative kernel centered at mu with spread sigma, then normalize to sum = mag.
    double[] k = new double[10];
    if (sigma <= 0) { // spike at nearest day if sigma == 0
      int d = (int) round(max(1, min(10, mu))) - 1;
      k[d] = 1.0;
    } else {
      for (int d = 1; d <= 10; d++) {
        double z = (d - mu) / sigma;
        k[d-1] = exp(-0.5 * z * z); // Gaussian shape (no need for sqrt(2π) since we renormalize)
      }
    }
    double sum = 0; for (double x : k) sum += x;
    if (sum == 0) Arrays.fill(k, 0.0); else { double s = mag / sum; for (int i=0;i<10;i++) k[i] *= s; }
    return k;
  }

  @Override public double[] visitBinaryExpr(Expr.Binary e) {
    double[] L = e.left.accept(this);
    double[] R = e.right.accept(this);
    double[] out = new double[10];
    // For both + and <- we sum elementwise under the A1 simplifying assumptions.
    for (int i = 0; i < 10; i++) out[i] = L[i] + R[i];
    return out;
  }

  @Override public double[] visitGroupingExpr(Expr.Grouping e) { return e.expression.accept(this); }
  @Override public double[] visitLiteralExpr(Expr.Literal e)   { return new double[10]; }
  @Override public double[] visitUnaryExpr(Expr.Unary e)       { return e.right.accept(this); }
  @Override public double[] visitVariableExpr(Expr.Variable e) { return new double[10]; }
  @Override public double[] visitAssignExpr(Expr.Assign e)     { return new double[10]; }
  @Override public double[] visitLogicalExpr(Expr.Logical e)   { return new double[10]; }
  @Override public double[] visitGetExpr(Expr.Get e)           { return new double[10]; }
  @Override public double[] visitSetExpr(Expr.Set e)           { return new double[10]; }
  @Override public double[] visitSuperExpr(Expr.Super e)       { return new double[10]; }
  @Override public double[] visitThisExpr(Expr.This e)         { return new double[10]; }
  @Override public double[] visitCallExpr(Expr.Call e)         { return new double[10]; }
}