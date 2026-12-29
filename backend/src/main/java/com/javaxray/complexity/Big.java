package com.javaxray.complexity;

/** A growth rate: n^n * (log n)^log, times exp^n (exp >= 2) or n! (exp == FACTORIAL). */
record Big(double n, int log, int exp) implements Comparable<Big> {

    static final int FACTORIAL = Integer.MAX_VALUE;
    static final Big ONE = new Big(0, 0, 0);
    static final Big LOG = new Big(0, 1, 0);
    static final Big SQRT = new Big(0.5, 0, 0);
    static final Big N = new Big(1, 0, 0);

    static Big exponential(int base) {
        return new Big(0, 0, Math.max(2, base));
    }

    Big times(Big o) {
        return new Big(n + o.n, log + o.log, Math.max(exp, o.exp));
    }

    Big max(Big o) {
        return compareTo(o) >= 0 ? this : o;
    }

    boolean constant() {
        return compareTo(ONE) == 0;
    }

    @Override
    public int compareTo(Big o) {
        if (exp != o.exp) {
            return Integer.compare(exp, o.exp);
        }
        if (Math.abs(n - o.n) > 1e-9) {
            return Double.compare(n, o.n);
        }
        return Integer.compare(log, o.log);
    }

    /** The part inside O( ), for example "n log n". */
    String inside() {
        StringBuilder s = new StringBuilder();
        if (Math.abs(n - 0.5) < 1e-9) {
            s.append("√n");
        } else if (n > 1e-9) {
            long whole = Math.round(n);
            if (Math.abs(n - whole) < 1e-9) {
                s.append(whole == 1 ? "n" : whole == 2 ? "n²" : whole == 3 ? "n³" : "n^" + whole);
            } else {
                s.append("n^").append(String.format(java.util.Locale.ROOT, "%.2f", n));
            }
        }
        if (log > 0) {
            s.append(s.length() > 0 ? " " : "").append(log == 1 ? "log n" : "log" + (log == 2 ? "²" : "^" + log) + " n");
        }
        if (exp != 0) {
            s.append(s.length() > 0 ? " · " : "").append(exp == FACTORIAL ? "n!" : exp + "ⁿ");
        }
        return s.length() == 0 ? "1" : s.toString();
    }

    String label() {
        return "O(" + inside() + ")";
    }

    String name() {
        if (exp == FACTORIAL) {
            return "Factorial";
        }
        if (exp != 0) {
            return "Exponential";
        }
        if (n < 1e-9) {
            return log == 0 ? "Constant" : log == 1 ? "Logarithmic" : "Polylogarithmic";
        }
        if (Math.abs(n - 0.5) < 1e-9 && log == 0) {
            return "Square root";
        }
        if (Math.abs(n - 1) < 1e-9) {
            return log == 0 ? "Linear" : log == 1 ? "Linearithmic" : "Polynomial";
        }
        if (log == 0 && Math.abs(n - 2) < 1e-9) {
            return "Quadratic";
        }
        if (log == 0 && Math.abs(n - 3) < 1e-9) {
            return "Cubic";
        }
        return "Polynomial";
    }

    Complexity.Order order() {
        return new Complexity.Order(label(), name(), n, log, exp == FACTORIAL ? -1 : exp);
    }
}
