package com.javaxray;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.javaxray.complexity.Complexity.Finding;
import com.javaxray.complexity.Complexity.Report;
import com.javaxray.complexity.ComplexityService;
import com.javaxray.library.Samples;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

/** The complexity analyser reads source code only, so these tests need no Spring context. */
class ComplexityTest {

    private final ComplexityService service = new ComplexityService();

    private Report analyse(String body) {
        return service.analyse("import java.util.*;\npublic class Main {\n" + body + "\n}\n");
    }

    private static String main(String statements) {
        return "public static void main(String[] args) {\n" + statements + "\n}";
    }

    private String time(String body) {
        Report r = analyse(body);
        assertEquals("OK", r.status(), String.valueOf(r.problems()));
        return r.summary().time() == null ? "?" : r.summary().time().label();
    }

    private String aux(String body) {
        Report r = analyse(body);
        assertEquals("OK", r.status(), String.valueOf(r.problems()));
        return r.summary().auxSpace() == null ? "?" : r.summary().auxSpace().label();
    }

    private static boolean hasPattern(Report r, String part) {
        return r.findings().stream().anyMatch(f -> f.pattern() != null && f.pattern().contains(part));
    }

    @Test
    void straightLineCodeIsConstant() {
        Report r = analyse(main("int a = 3; int b = 4; System.out.println(a + b);"));
        assertEquals("O(1)", r.summary().time().label());
        assertEquals("Constant", r.summary().time().name());
        assertEquals("O(1)", r.summary().auxSpace().label());
        assertEquals("O(1)", r.summary().totalSpace().label());
        assertEquals("High", r.summary().confidence());
    }

    @Test
    void singleLoops() {
        assertEquals("O(n)", time(main("int n = 8; int s = 0; for (int i = 0; i < n; i++) { s += i; }")));
        assertEquals("O(n)", time(main("int n = 8; while (n > 0) { n--; }")));
        assertEquals("O(n)", time(main("int[] a = {4, 2, 9}; int s = 0; for (int x : a) { s += x; }")));
        assertEquals("O(n)", time(main("int n = 9; for (int i = n; i >= 1; i -= 2) { System.out.println(i); }")));
    }

    @Test
    void aLoopBetweenTwoWrittenNumbersIsConstant() {
        Report r = analyse(main("for (int i = 1; i <= 5; i++) { System.out.println(i); }"));
        assertEquals("O(1)", r.summary().time().label());
        Finding loop = r.findings().stream().filter(f -> f.kind().equals("loop")).findFirst().orElseThrow();
        assertEquals("Fixed number of rounds", loop.pattern());
        assertTrue(loop.assumption().contains("O(n)"));
        assertEquals("O(1)", time(main("int i = 1; while (i <= 5) { i++; }")));
    }

    @Test
    void nestedLoopsMultiply() {
        assertEquals("O(n²)", time(main("int n = 4; for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) System.out.println(i * j);")));
        assertEquals("O(n²)", time(main("int n = 4; for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++) System.out.println(i * j);")));
        assertEquals("O(n²)", time(main("int n = 4; for (int i = 0; i < n; i++) for (int j = 0; j < i; j++) System.out.println(i * j);")));
        Report cubic = analyse(main("int n = 3; int[][] a = new int[n][n], b = new int[n][n], c = new int[n][n];\n"
                + "for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) for (int k = 0; k < n; k++) c[i][j] += a[i][k] * b[k][j];"));
        assertEquals("O(n³)", cubic.summary().time().label());
        assertEquals("Cubic", cubic.summary().time().name());
        assertEquals(3, cubic.summary().maxLoopDepth());
        assertEquals("O(n²)", cubic.summary().auxSpace().label());
        assertTrue(hasPattern(cubic, "matrix-multiplication"));
        // a fixed inner loop does not add a factor of n
        assertEquals("O(n)", time(main("int n = 4; for (int i = 0; i < n; i++) for (int j = 0; j < 3; j++) System.out.println(i * j);")));
    }

    @Test
    void sequentialLoopsAdd() {
        Report r = analyse(main("int n = 4; for (int i = 0; i < n; i++) System.out.println(i);\n"
                + "for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) System.out.println(j);"));
        assertEquals("O(n²)", r.summary().time().label());
        Finding seq = r.findings().stream().filter(f -> f.kind().equals("sequential")).findFirst().orElseThrow();
        assertTrue(seq.explanation().contains("O(n) + O(n²)"), seq.explanation());
        assertEquals(3, r.summary().loops());
    }

    @Test
    void multiplyingOrDividingTheCounterIsLogarithmic() {
        assertEquals("O(log n)", time(main("int n = 64; for (int i = 1; i < n; i *= 2) System.out.println(i);")));
        assertEquals("O(log n)", time(main("int n = 64; while (n > 1) { n = n / 2; }")));
        assertEquals("O(log n)", time(main("int n = 12345; int digits = 0; while (n > 0) { n /= 10; digits++; }")));
        assertEquals("O(n log n)", time(main("int n = 16; for (int i = 0; i < n; i++) for (int j = 1; j < n; j *= 2) System.out.println(j);")));
        // 1 + 2 + 4 + ... + n is about 2n
        assertEquals("O(n)", time(main("int n = 16; for (int i = 1; i <= n; i *= 2) for (int j = 0; j < i; j++) System.out.println(j);")));
        assertEquals("O(√n)", time(main("int n = 49; for (int i = 1; i * i <= n; i++) System.out.println(i);")));
    }

    @Test
    void searching() {
        Report linear = analyse("static int find(int[] a, int t) { for (int i = 0; i < a.length; i++) { if (a[i] == t) return i; } return -1; }\n"
                + main("int[] data = {4, 8, 15}; System.out.println(find(data, 15));"));
        assertEquals("O(n)", linear.summary().time().label());
        assertEquals("O(1)", linear.summary().auxSpace().label());
        assertEquals("O(n)", linear.summary().totalSpace().label());
        assertTrue(hasPattern(linear, "Linear search"));
        assertTrue(linear.findings().stream().anyMatch(f -> f.kind().equals("loop") && f.explanation().contains("worst case")));

        Report binary = analyse("static int find(int[] a, int t) { int lo = 0, hi = a.length - 1;\n"
                + "while (lo <= hi) { int mid = (lo + hi) / 2; if (a[mid] == t) return mid; if (a[mid] < t) lo = mid + 1; else hi = mid - 1; }\n"
                + "return -1; }\n" + main("int[] data = {4, 8, 15}; System.out.println(find(data, 15));"));
        assertEquals("O(log n)", binary.summary().time().label());
        assertEquals("Logarithmic", binary.summary().time().name());
        assertTrue(hasPattern(binary, "Binary search"));

        Report recursive = analyse("static int find(int[] a, int t, int lo, int hi) { if (lo > hi) return -1; int mid = lo + (hi - lo) / 2;\n"
                + "if (a[mid] == t) return mid; if (a[mid] < t) return find(a, t, mid + 1, hi); return find(a, t, lo, mid - 1); }\n"
                + main("int[] data = {4, 8, 15}; System.out.println(find(data, 15, 0, 2));"));
        assertEquals("O(log n)", recursive.summary().time().label());
        assertEquals("O(log n)", recursive.summary().auxSpace().label());
        assertEquals(2, recursive.summary().recursiveCalls());
    }

    @Test
    void sorting() {
        Report bubble = analyse(main("int[] a = {5, 1, 4}; int n = a.length;\n"
                + "for (int i = 0; i < n - 1; i++) for (int j = 0; j < n - 1 - i; j++) if (a[j] > a[j + 1]) { int t = a[j]; a[j] = a[j + 1]; a[j + 1] = t; }"));
        assertEquals("O(n²)", bubble.summary().time().label());
        assertEquals("O(1)", bubble.summary().auxSpace().label());
        assertEquals("O(n)", bubble.summary().totalSpace().label());
        assertTrue(hasPattern(bubble, "Bubble sort"));

        Report insertion = analyse(main("int[] a = {5, 1, 4};\n"
                + "for (int i = 1; i < a.length; i++) { int key = a[i]; int j = i - 1; while (j >= 0 && a[j] > key) { a[j + 1] = a[j]; j--; } a[j + 1] = key; }"));
        assertEquals("O(n²)", insertion.summary().time().label());
        assertTrue(hasPattern(insertion, "Insertion sort"));

        assertEquals("O(n log n)", time(main("int[] a = {5, 1, 4}; Arrays.sort(a); System.out.println(a[0]);")));

        Report merge = analyse("""
                static void sort(int[] a, int lo, int hi) {
                    if (lo >= hi) return;
                    int mid = (lo + hi) / 2;
                    sort(a, lo, mid);
                    sort(a, mid + 1, hi);
                    merge(a, lo, mid, hi);
                }
                static void merge(int[] a, int lo, int mid, int hi) {
                    int[] tmp = new int[hi - lo + 1];
                    int i = lo, j = mid + 1, k = 0;
                    while (i <= mid && j <= hi) tmp[k++] = a[i] <= a[j] ? a[i++] : a[j++];
                    while (i <= mid) tmp[k++] = a[i++];
                    while (j <= hi) tmp[k++] = a[j++];
                    for (int x = 0; x < tmp.length; x++) a[lo + x] = tmp[x];
                }
                """ + main("int[] data = {4, 1, 3}; sort(data, 0, 2);"));
        assertEquals("O(n log n)", merge.summary().time().label());
        assertEquals("Linearithmic", merge.summary().time().name());
        assertEquals("O(n)", merge.summary().auxSpace().label());
        assertTrue(hasPattern(merge, "merge-sort"));

        Report quick = analyse("""
                static void sort(int[] a, int lo, int hi) {
                    if (lo >= hi) return;
                    int p = partition(a, lo, hi);
                    sort(a, lo, p - 1);
                    sort(a, p + 1, hi);
                }
                static int partition(int[] a, int lo, int hi) {
                    int pivot = a[hi], i = lo - 1;
                    for (int j = lo; j < hi; j++) if (a[j] < pivot) { i++; int t = a[i]; a[i] = a[j]; a[j] = t; }
                    int t = a[i + 1]; a[i + 1] = a[hi]; a[hi] = t;
                    return i + 1;
                }
                """ + main("int[] data = {4, 1, 3}; sort(data, 0, 2);"));
        assertEquals("O(n²)", quick.summary().time().label());
        assertEquals("Medium", quick.summary().confidence());
        assertTrue(quick.findings().stream().anyMatch(f -> f.assumption() != null && f.assumption().contains("O(n log n)")));
    }

    @Test
    void recursion() {
        Report fact = analyse("static int fact(int n) { if (n <= 1) return 1; return n * fact(n - 1); }\n"
                + main("System.out.println(fact(5));"));
        assertEquals("O(n)", fact.summary().time().label());
        assertEquals("O(n)", fact.summary().auxSpace().label());
        assertTrue(fact.findings().stream().anyMatch(f -> f.kind().equals("stack") && f.auxiliary()));
        assertTrue(fact.findings().stream().anyMatch(f -> f.kind().equals("call") && f.assumption() != null));

        Report fib = analyse("static int fib(int n) { if (n < 2) return n; return fib(n - 1) + fib(n - 2); }\n"
                + main("System.out.println(fib(6));"));
        assertEquals("O(2ⁿ)", fib.summary().time().label());
        assertEquals("Exponential", fib.summary().time().name());
        assertEquals(2, fib.summary().time().exp());
        assertEquals("O(n)", fib.summary().auxSpace().label());
        assertTrue(hasPattern(fib, "Fibonacci"));

        assertEquals("O(2ⁿ)", time("static void hanoi(int n, char a, char b, char c) { if (n == 0) return; hanoi(n - 1, a, c, b); System.out.println(a); hanoi(n - 1, c, b, a); }\n"
                + main("hanoi(3, 'A', 'B', 'C');")));

        Report memo = analyse("static long[] memo = new long[50];\n"
                + "static long fib(int n) { if (n < 2) return n; if (memo[n] != 0) return memo[n]; memo[n] = fib(n - 1) + fib(n - 2); return memo[n]; }\n"
                + main("System.out.println(fib(30));"));
        assertEquals("O(n)", memo.summary().time().label());
        assertTrue(hasPattern(memo, "Memoised"));

        assertEquals("O(log n)", time("static int gcd(int a, int b) { return b == 0 ? a : gcd(b, a % b); }\n" + main("System.out.println(gcd(48, 18));")));

        Report perms = analyse("""
                static void permute(int[] a, int k) {
                    if (k == a.length) { System.out.println(Arrays.toString(a)); return; }
                    for (int i = k; i < a.length; i++) {
                        int t = a[k]; a[k] = a[i]; a[i] = t;
                        permute(a, k + 1);
                        t = a[k]; a[k] = a[i]; a[i] = t;
                    }
                }
                """ + main("int[] data = {1, 2, 3}; permute(data, 0);"));
        assertEquals("Factorial", perms.summary().time().name());
        assertEquals(-1, perms.summary().time().exp());

        // only one branch of an if runs, so this is one call per level, not two
        assertEquals("O(n)", time("static int f(int n) { if (n <= 0) return 0; if (n % 2 == 0) return f(n - 1); else return 1 + f(n - 1); }\n"
                + main("System.out.println(f(9));")));
    }

    @Test
    void spaceIsSplitIntoAuxiliaryAndTotal() {
        Report list = analyse(main("int n = 5; List<Integer> squares = new ArrayList<>(); for (int i = 0; i < n; i++) squares.add(i * i); System.out.println(squares);"));
        assertEquals("O(n)", list.summary().auxSpace().label());
        assertTrue(list.findings().stream().anyMatch(f -> f.kind().equals("collection") && f.order().label().equals("O(n)") && f.dominant()));

        assertEquals("O(1)", aux(main("int n = 5; List<Integer> one = new ArrayList<>(); one.add(n); System.out.println(one);")));
        assertEquals("O(n)", aux(main("int n = 5; int[] copy = new int[n]; System.out.println(copy.length);")));
        assertEquals("O(n²)", aux(main("int n = 5; int[][] grid = new int[n][n]; System.out.println(grid.length);")));
        assertEquals("O(1)", aux(main("int[] fixed = new int[10]; System.out.println(fixed.length);")));
        assertEquals("O(n)", aux(main("int[] a = {3, 1, 2}; int[] b = a.clone(); System.out.println(b[0]);")));

        Report input = analyse(main("int[] a = {3, 1, 2}; int s = 0; for (int x : a) s += x; System.out.println(s);"));
        assertEquals("O(1)", input.summary().auxSpace().label());
        assertEquals("O(n)", input.summary().totalSpace().label());
        assertTrue(input.findings().stream().anyMatch(f -> f.kind().equals("input") && !f.auxiliary()));
        assertTrue(input.findings().stream().anyMatch(f -> f.kind().equals("variables")));
    }

    @Test
    void methodCallsCarryTheirCost() {
        Report r = analyse("static int sum(int[] a) { int s = 0; for (int x : a) s += x; return s; }\n"
                + main("int[] data = {1, 2, 3}; int n = data.length; for (int i = 0; i < n; i++) System.out.println(sum(data));"));
        assertEquals("O(n²)", r.summary().time().label());
        assertTrue(r.findings().stream().anyMatch(f -> f.kind().equals("call") && f.title().contains("sum")));
        assertEquals(2, r.methods().size());
        assertEquals("O(n)", r.methods().get(0).time().label());

        Report unused = analyse("static void slow(int n) { for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) System.out.println(j); }\n"
                + main("System.out.println(1);"));
        assertEquals("O(1)", unused.summary().time().label());
        assertTrue(unused.summary().observations().stream().anyMatch(o -> o.contains("never called")));
        assertFalse(unused.methods().get(0).called());
    }

    @Test
    void whatCannotBeWorkedOutIsReportedAsUnknown() {
        Report queue = analyse(main("Deque<Integer> q = new ArrayDeque<>(); q.add(1); while (!q.isEmpty()) { int x = q.poll(); if (x < 5) q.add(x + 1); }"));
        assertEquals("OK", queue.status());
        assertNull(queue.summary().time());
        assertEquals("Low", queue.summary().confidence());
        assertFalse(queue.summary().undetermined().isEmpty());
        assertTrue(queue.findings().stream().anyMatch(f -> f.kind().equals("loop") && f.order() == null));

        assertEquals("?", time(main("int n = 27; while (n != 1) { if (n % 2 == 0) n = n / 2; else n = 3 * n + 1; }")));
        assertEquals("?", time("static boolean even(int n) { return n == 0 || odd(n - 1); }\nstatic boolean odd(int n) { return n != 0 && even(n - 1); }\n"
                + main("System.out.println(even(4));")));
        assertEquals("?", time("static int f(int n, int m) { if (n == 0) return m; return f(m, n); }\n" + main("System.out.println(f(1, 2));")));
    }

    @Test
    void compileErrorsAreReportedInsteadOfAGuess() {
        Report r = service.analyse("public class Main { public static void main(String[] a) { int x = ; } }");
        assertEquals("COMPILE_ERROR", r.status());
        assertNull(r.summary());
        assertFalse(r.problems().isEmpty());
        assertEquals(1, r.problems().get(0).line());
        Report unknownName = service.analyse("public class Main { public static void main(String[] a) { y = 1; } }");
        assertEquals("COMPILE_ERROR", unknownName.status());
        assertNotNull(unknownName.problems().get(0).hint());
    }

    @Test
    void findingsPointAtTheRightLines() {
        Report r = service.analyse("""
                public class Main {
                    public static void main(String[] args) {
                        int n = 4;
                        for (int i = 0; i < n; i++) {
                            for (int j = 0; j < n; j++) {
                                System.out.println(i + j);
                            }
                        }
                    }
                }
                """);
        Finding outer = r.findings().stream().filter(f -> f.kind().equals("nested")).findFirst().orElseThrow();
        assertEquals(4, outer.from());
        assertEquals(8, outer.to());
        assertTrue(outer.dominant());
        assertEquals("High", outer.confidence());
        Finding inner = r.findings().stream().filter(f -> f.kind().equals("loop")).findFirst().orElseThrow();
        assertEquals(5, inner.from());
        assertEquals(7, inner.to());
        assertEquals("O(n)", inner.order().label());
        assertFalse(inner.dominant());
    }

    static Stream<Samples.Sample> samples() {
        return Samples.ALL.stream();
    }

    @ParameterizedTest
    @MethodSource("samples")
    void everySampleIsAnalysed(Samples.Sample sample) {
        Report r = service.analyse(sample.source());
        assertEquals("OK", r.status(), String.valueOf(r.problems()));
        assertNotNull(r.summary().time(), sample.id() + " " + r.summary().undetermined());
        assertNotNull(r.summary().auxSpace());
        assertFalse(r.methods().isEmpty());
        for (Finding f : r.findings()) {
            assertNotNull(f.explanation(), f.title());
            assertFalse(f.title().isBlank());
            assertTrue(f.from() >= 1 && f.to() >= f.from(), f.title());
        }
    }
}
