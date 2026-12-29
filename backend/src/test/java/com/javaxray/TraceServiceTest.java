package com.javaxray;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.javaxray.library.Samples;
import com.javaxray.runner.BytecodeService;
import com.javaxray.runner.CompilerService;
import com.javaxray.runner.Limits;
import com.javaxray.trace.Trace.Frame;
import com.javaxray.trace.Trace.HeapObject;
import com.javaxray.trace.Trace.Result;
import com.javaxray.trace.Trace.Status;
import com.javaxray.trace.Trace.Step;
import com.javaxray.trace.Trace.StepType;
import com.javaxray.trace.Trace.Var;
import com.javaxray.trace.TraceService;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Runs real programs through javac, javap and the JDI tracer. */
class TraceServiceTest {

    private final TraceService tracer = service(500, 15000);

    private static TraceService service(int maxSteps, long timeoutMs) {
        return new TraceService(new CompilerService(), new BytecodeService(),
                new Limits(maxSteps, timeoutMs, 20000, 10000));
    }

    private static String sample(String id) {
        return Samples.ALL.stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow().source();
    }

    private static Var var(Frame frame, String name) {
        return frame.vars().stream().filter(v -> v.name().equals(name)).findFirst().orElse(null);
    }

    private static Frame top(Step step) {
        return step.frames().get(step.frames().size() - 1);
    }

    static Stream<Samples.Sample> samples() {
        return Samples.ALL.stream();
    }

    @ParameterizedTest
    @MethodSource("samples")
    void everySampleRunsToTheEnd(Samples.Sample sample) {
        Result result = tracer.trace(sample.source(), "");
        assertEquals(Status.OK, result.status(), result.message() + result.problems() + result.stderr());
        assertEquals(StepType.START, result.steps().get(0).type());
        assertEquals(StepType.END, result.steps().get(result.steps().size() - 1).type());
        assertFalse(result.stdout().isEmpty());
        assertEquals("", result.stderr());
        assertEquals(result.stdout().length(), result.steps().get(result.steps().size() - 1).outLen());
        for (Step step : result.steps()) {
            assertEquals(result.steps().indexOf(step), step.index());
            for (Frame frame : step.frames()) {
                for (Var v : frame.vars()) {
                    if (v.value().ref() != null) {      // every reference must point at a heap object
                        assertTrue(step.heap().stream().anyMatch(o -> o.id() == v.value().ref()), v.toString());
                    }
                }
            }
        }
    }

    @Test
    void variablesAppearWithTheirValuesLineByLine() {
        Result result = tracer.trace(sample("variables"), "");
        assertEquals("Sum = 10\nProduct = 21\nAverage = 5.0\na > b ? true\n",
                result.stdout().replace("\r", ""));
        Step atLine5 = result.steps().stream().filter(s -> s.line() == 5).findFirst().orElseThrow();
        assertEquals("7", var(top(atLine5), "a").value().text());
        assertEquals("3", var(top(atLine5), "b").value().text());
        assertEquals(null, var(top(atLine5), "sum"));
        Step atLine6 = result.steps().stream().filter(s -> s.line() == 6).findFirst().orElseThrow();
        assertEquals("10", var(top(atLine6), "sum").value().text());
        assertTrue(atLine6.changes().contains("New variable sum = 10"), atLine6.changes().toString());
        // output arrives exactly when its println line has run
        Step atLine10 = result.steps().stream().filter(s -> s.line() == 10).findFirst().orElseThrow();
        assertEquals("Sum = 10", result.stdout().substring(0, atLine10.outLen()).strip());
    }

    @Test
    void recursionGrowsAndShrinksTheStack() {
        Result result = tracer.trace(sample("recursion"), "");
        int deepest = result.steps().stream().mapToInt(s -> s.frames().size()).max().orElse(0);
        assertEquals(5, deepest);       // main + factorial(4..1)
        List<String> returns = result.steps().stream().filter(s -> s.type() == StepType.RETURN)
                .map(Step::explanation).toList();
        assertTrue(returns.get(0).startsWith("factorial returns 1."), returns.toString());
        assertTrue(returns.get(3).startsWith("factorial returns 24."), returns.toString());
        assertEquals("4! = 24", result.stdout().strip());
    }

    @Test
    void twoVariablesCanReferToOneObject() {
        Result result = tracer.trace(sample("objects"), "");
        Step afterAlias = result.steps().stream()
                .filter(s -> s.line() == 19 && s.type() == StepType.LINE).findFirst().orElseThrow();
        Var p = var(top(afterAlias), "p");
        Var q = var(top(afterAlias), "q");
        assertNotNull(p.value().ref());
        assertEquals(p.value().ref(), q.value().ref());
        HeapObject point = afterAlias.heap().stream().filter(o -> o.id() == p.value().ref()).findFirst()
                .orElseThrow();
        assertEquals("object", point.kind());
        assertEquals("Point", point.type());
        assertEquals("1", point.fields().get(0).value().text());
        assertTrue(result.steps().stream().anyMatch(s -> s.changes().contains("Point #" + point.id()
                + ": x changed from 1 to 6")));
        assertTrue(result.classLoads().stream().anyMatch(c -> c.className().equals("Point")));
    }

    @Test
    void arraysAndStaticsAreShown() {
        Result arrays = tracer.trace(sample("arrays"), "");
        assertTrue(arrays.steps().stream().anyMatch(s -> s.changes().stream()
                .anyMatch(c -> c.endsWith("[0] changed from 40 to 99"))));
        Result statics = tracer.trace(sample("static-counter"), "");
        assertTrue(statics.steps().stream().anyMatch(s -> s.changes()
                .contains("Static field Counter.created changed from 1 to 2")));
    }

    @Test
    void bytecodeIsLinkedToSourceLines() {
        Result result = tracer.trace(sample("method-call"), "");
        var square = result.classes().get(0).methods().stream().filter(m -> m.name().equals("square"))
                .findFirst().orElseThrow();
        assertEquals("(I)I", square.descriptor());
        assertEquals("iload_0", square.instructions().get(0).text());
        assertEquals(3, square.instructions().get(0).line());
        assertTrue(square.instructions().stream().anyMatch(i -> i.text().equals("ireturn") && i.line() == 4));
        // every step can be found in the bytecode listing
        for (Step step : result.steps()) {
            if (step.type() == StepType.LINE) {
                assertTrue(result.classes().stream().filter(c -> c.name().equals(step.className()))
                        .flatMap(c -> c.methods().stream())
                        .filter(m -> m.name().equals(step.method()) && m.descriptor().equals(step.descriptor()))
                        .flatMap(m -> m.instructions().stream())
                        .anyMatch(i -> i.offset() == step.codeIndex() && i.line() == step.line()),
                        step.toString());
            }
        }
    }

    @Test
    void caughtAndUncaughtExceptions() {
        Result caught = tracer.trace(sample("exception"), "");
        Step thrown = caught.steps().stream().filter(s -> s.type() == StepType.EXCEPTION).findFirst()
                .orElseThrow();
        assertTrue(thrown.explanation().startsWith("ArithmeticException (/ by zero) is thrown at line 3."),
                thrown.explanation());
        assertTrue(thrown.explanation().contains("catch block at line 10"), thrown.explanation());

        Result uncaught = tracer.trace("""
                public class Main {
                    public static void main(String[] args) {
                        int[] a = new int[2];
                        a[5] = 1;
                    }
                }
                """, "");
        assertEquals(Status.RUNTIME_ERROR, uncaught.status());
        assertTrue(uncaught.message().contains("ArrayIndexOutOfBoundsException"), uncaught.message());
        assertTrue(uncaught.stderr().contains("ArrayIndexOutOfBoundsException"));
    }

    @Test
    void compileErrorsAreReportedWithLineAndHint() {
        Result result = tracer.trace("""
                public class Main {
                    public static void main(String[] args) {
                        int x = 5
                        System.out.println(y);
                    }
                }
                """, "");
        assertEquals(Status.COMPILE_ERROR, result.status());
        assertEquals(3, result.problems().get(0).line());
        assertNotNull(result.problems().get(0).hint());
        assertTrue(result.steps().isEmpty());

        Result noMain = tracer.trace("class A { void f() {} }", "");
        assertEquals(Status.COMPILE_ERROR, noMain.status());
        assertTrue(noMain.message().contains("No main method"));
    }

    @Test
    void endlessProgramsAreStopped() {
        String loop = """
                public class Main {
                    public static void main(String[] args) {
                        int i = 0;
                        while (true) {
                            i++;
                            i--;
                        }
                    }
                }
                """;
        Result bySteps = service(60, 15000).trace(loop, "");
        assertEquals(Status.LIMIT_REACHED, bySteps.status());
        assertEquals(60, bySteps.steps().size());

        Result byTime = service(500, 1500).trace("""
                public class Main {
                    public static void main(String[] args) {
                        while (true) { }
                    }
                }
                """, "");
        assertEquals(Status.LIMIT_REACHED, byTime.status());
        assertTrue(byTime.message().contains("seconds"), byTime.message());
    }

    @Test
    void inputCollectionsAndOtherClassNames() {
        Result result = tracer.trace("""
                import java.util.ArrayList;
                import java.util.HashMap;
                import java.util.Scanner;

                public class Shop {
                    public static void main(String[] args) {
                        Scanner in = new Scanner(System.in);
                        int n = in.nextInt();
                        ArrayList<Integer> list = new ArrayList<>();
                        HashMap<String, Integer> stock = new HashMap<>();
                        for (int i = 0; i < n; i++) {
                            list.add(i * 10);
                        }
                        stock.put("pen", 4);
                        StringBuilder sb = new StringBuilder("ab");
                        sb.append("c");
                        System.out.println(list + " " + stock + " " + sb);
                    }
                }
                """, "3\n");
        assertEquals(Status.OK, result.status(), result.message() + result.stderr());
        assertEquals("[0, 10, 20] {pen=4} abc", result.stdout().strip());
        Step last = result.steps().get(result.steps().size() - 3);
        HeapObject list = last.heap().stream().filter(o -> o.kind().equals("list")).findFirst().orElseThrow();
        assertEquals(List.of("0", "10", "20"), list.fields().stream().map(f -> f.value().text()).toList());
        HeapObject map = last.heap().stream().filter(o -> o.kind().equals("map")).findFirst().orElseThrow();
        assertEquals("\"pen\"", map.fields().get(0).name());
        assertEquals("4", map.fields().get(0).value().text());
        assertTrue(last.heap().stream().anyMatch(o -> o.text().equals("\"abc\"")));
    }

    // ---------------------------------------------------------------- operand stack

    private static List<String> texts(com.javaxray.trace.OperandSimulator.StepOperands o) {
        return o.micro().stream().map(m -> m.text().replaceAll(" .*", "")).toList();
    }

    private static List<List<String>> stacks(com.javaxray.trace.OperandSimulator.StepOperands o) {
        return o.micro().stream().map(m -> m.stack()).toList();
    }

    @ParameterizedTest
    @MethodSource("samples")
    void operandStackIsFollowedThroughEverySample(Samples.Sample sample) {
        Result result = tracer.trace(sample.source(), "");
        assertEquals(result.steps().size(), result.operands().size());
        int instructions = 0;
        for (Step step : result.steps()) {
            var operands = result.operands().get(step.index());
            assertTrue(operands.complete(), "step " + step.index() + " line " + step.line() + " " + operands);
            instructions += operands.micro().size();
            if (step.type() == StepType.RETURN) {     // a method always ends with an empty operand stack
                assertEquals(List.of(), operands.micro().get(operands.micro().size() - 1).stack(), "step " + step.index());
            }
        }
        assertTrue(instructions > 10);
        assertFalse(result.operands().toString().contains("?"), result.operands().toString());
    }

    @Test
    void operandStackShowsArithmetic() {
        Result result = tracer.trace(sample("variables"), "");
        Step line5 = result.steps().stream().filter(s -> s.line() == 5).findFirst().orElseThrow();
        var operands = result.operands().get(line5.index());
        assertEquals(List.of(), operands.start());
        assertEquals(List.of("iload_1", "iload_2", "iadd", "istore_3"), texts(operands));
        assertEquals(List.of(List.of("7"), List.of("7", "3"), List.of("10"), List.of()), stacks(operands));
        assertEquals("7 + 3 = 10", operands.micro().get(2).note());
        assertEquals("pops 10 and saves it in sum", operands.micro().get(3).note());
        // sum / 2.0 : int to double, then a double division
        Step line7 = result.steps().stream().filter(s -> s.line() == 7).findFirst().orElseThrow();
        assertEquals(List.of(List.of("10"), List.of("10.0"), List.of("10.0", "2.0"), List.of("5.0"), List.of()),
                stacks(result.operands().get(line7.index())));
        // a > b : the comparison jumps, and the boolean is the int 1
        Step line8 = result.steps().stream().filter(s -> s.line() == 8).findFirst().orElseThrow();
        var compare = result.operands().get(line8.index());
        assertTrue(compare.micro().get(2).note().startsWith("7 <= 3 is false"), compare.toString());
        assertEquals("pops 1 and saves it in bigger", compare.micro().get(compare.micro().size() - 1).note());
    }

    @Test
    void operandStackSurvivesMethodCalls() {
        Result result = tracer.trace(sample("recursion"), "");
        // return n * factorial(n - 1): n waits on the operand stack while the inner call runs
        List<Step> back = result.steps().stream()
                .filter(s -> s.type() == StepType.LINE && s.explanation().startsWith("Back in factorial")).toList();
        var first = result.operands().get(back.get(0).index());
        assertEquals(List.of("2"), first.start());
        assertEquals(List.of(List.of("2", "1"), List.of("2")), stacks(first));
        assertEquals("factorial returned 1, which is pushed", first.micro().get(0).note());
        assertEquals("2 * 1 = 2", first.micro().get(1).note());
        var last = result.operands().get(back.get(2).index());
        assertEquals(List.of(List.of("4", "6"), List.of("24")), stacks(last));
        // the call itself: arguments leave the caller's operand stack
        Step call = result.steps().stream().filter(s -> s.line() == 6 && s.type() == StepType.LINE).findFirst()
                .orElseThrow();
        var before = result.operands().get(call.index());
        assertEquals(List.of("iload_0", "iload_0", "iconst_1", "isub", "invokestatic"), texts(before));
        assertEquals(List.of("4"), before.micro().get(4).stack());
    }

    @Test
    void operandStackFillsInLibraryResultsAndObjects() {
        Result strings = tracer.trace(sample("strings"), "");
        Step line4 = strings.steps().stream().filter(s -> s.line() == 4).findFirst().orElseThrow();
        var upper = strings.operands().get(line4.index());
        assertEquals(List.of(List.of("\"java\""), List.of("\"JAVA\""), List.of()), stacks(upper));

        Result objects = tracer.trace(sample("objects"), "");
        Step move = objects.steps().stream().filter(s -> s.line() == 11).findFirst()
                .orElseThrow();
        var add = objects.operands().get(move.index());
        assertEquals(List.of("aload_0", "aload_0", "getfield", "iload_1", "iadd", "putfield"), texts(add));
        assertEquals(List.of("Point #2", "1", "5"), add.micro().get(3).stack());
        assertTrue(add.micro().get(5).note().startsWith("stores 6 in field x of Point #2"), add.toString());

        Result arrays = tracer.trace(sample("arrays"), "");
        assertTrue(arrays.operands().toString().contains("stores 99 in element [0] of int[] #"));
        assertTrue(arrays.operands().toString().contains("reads element [1] of int[] #"));
    }

    @Test
    void operandStackHandlesConditionsOnLibraryResults() {
        Result result = tracer.trace("""
                public class Main {
                    public static void main(String[] args) {
                        String word = "java";
                        int points = 0;
                        if (word.equals("java")) {
                            points = 10;
                        } else {
                            points = 20;
                        }
                        if (word.length() > 3) points++;
                        long big = 5L * points;
                        char c = word.charAt(0);
                        c++;
                        System.out.println(points + " " + big + " " + c);
                    }
                }
                """, "");
        assertEquals("11 55 k", result.stdout().strip());
        for (Step step : result.steps()) {
            assertTrue(result.operands().get(step.index()).complete(), "step " + step.index() + " line " + step.line());
        }
        Step line5 = result.steps().stream().filter(s -> s.line() == 5).findFirst().orElseThrow();
        var branch = result.operands().get(line5.index());
        assertTrue(branch.micro().get(branch.micro().size() - 1).note().endsWith("was false, so it goes on"),
                branch.toString());
        Step line11 = result.steps().stream().filter(s -> s.line() == 11).findFirst().orElseThrow();
        assertTrue(result.operands().get(line11.index()).toString().contains("5 * 11 = 55"));
    }
}
