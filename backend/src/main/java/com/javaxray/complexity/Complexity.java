package com.javaxray.complexity;

import com.javaxray.runner.CompilerService;
import java.util.List;

/** What the complexity analyser reports. Everything here is an estimate made by reading the source, not a measurement. */
public final class Complexity {

    private Complexity() {
    }

    /**
     * A growth rate such as O(n log n): n^nPow * (log n)^logPow, times base^n when exp is 2 or more,
     * times n! when exp is -1. The numbers let the page draw the curve.
     */
    public record Order(String label, String name, double nPow, int logPow, int exp) {
    }

    /**
     * One thing the analyser noticed. section is "time" or "space"; lines are the key lines,
     * from..to is the whole construct. order is null when it could not be worked out.
     */
    public record Finding(int id, String section, String kind, String title, Order order, String confidence,
                          List<Integer> lines, int from, int to, String pattern, String explanation,
                          String assumption, boolean auxiliary, boolean dominant) {
    }

    public record MethodResult(String name, int line, int to, Order time, Order space, boolean recursive,
                               boolean called) {
    }

    /** time, auxSpace and totalSpace are null when they could not be determined reliably. */
    public record Summary(Order time, Order auxSpace, Order totalSpace, String confidence, int loops,
                          int maxLoopDepth, int recursiveCalls, int allocations, List<String> observations,
                          List<String> assumptions, List<String> undetermined) {
    }

    public record Report(String status, String message, List<CompilerService.Problem> problems, Summary summary,
                         List<Finding> findings, List<MethodResult> methods) {
    }
}
