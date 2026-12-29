package com.javaxray.complexity;

import com.javaxray.complexity.Complexity.Finding;
import com.javaxray.complexity.Complexity.MethodResult;
import com.javaxray.complexity.Complexity.Report;
import com.javaxray.complexity.Complexity.Summary;
import com.javaxray.runner.CompilerService;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.LabeledStatementTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LineMap;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.SynchronizedTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.lang.model.element.Modifier;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/**
 * Estimates time and space complexity by reading the syntax tree that javac builds for the program.
 * It recognises common loop and recursion shapes. Anything it does not recognise is reported as
 * "could not determine" rather than guessed.
 */
final class Analyser {

    private static final Set<String> COLLECTIONS = Set.copyOf(List.of("ArrayList", "LinkedList", "HashMap", "HashSet", "TreeMap",
            "TreeSet", "Stack", "ArrayDeque", "PriorityQueue", "StringBuilder", "StringBuffer", "Vector", "Hashtable",
            "LinkedHashMap", "LinkedHashSet", "List", "Map", "Set", "Queue", "Deque", "Collection"));
    private static final Set<String> HASHED = Set.copyOf(List.of("HashMap", "HashSet", "LinkedHashMap", "LinkedHashSet", "Map",
            "Set", "Hashtable"));
    private static final Set<String> SORTED = Set.copyOf(List.of("TreeMap", "TreeSet", "PriorityQueue"));
    private static final Set<String> GROW = Set.copyOf(List.of("add", "put", "push", "offer", "append", "addLast", "addFirst",
            "insert", "offerLast", "offerFirst", "putIfAbsent", "addElement"));
    private static final Set<String> LINEAR_CALLS = Set.copyOf(List.of("fill", "copyOf", "copyOfRange", "arraycopy", "clone",
            "shuffle", "frequency", "addAll", "containsAll", "removeAll", "retainAll", "toCharArray", "split",
            "replace", "replaceAll", "join", "repeat", "substring", "stream", "toArray", "containsValue", "deepToString"));
    private static final Set<String> COPYING_CALLS = Set.copyOf(List.of("copyOf", "copyOfRange", "clone", "toCharArray", "split",
            "toArray", "substring", "repeat"));
    private static final Set<String> CHEAP_CALLS = Set.copyOf(List.of("println", "print", "printf", "format", "length", "size",
            "isEmpty", "charAt", "add", "put", "get", "set", "push", "pop", "peek", "offer", "poll", "append", "equals",
            "equalsIgnoreCase", "hashCode", "compareTo", "parseInt", "parseDouble", "parseLong", "valueOf", "nextInt",
            "nextLine", "next", "nextDouble", "nextLong", "nextBoolean", "hasNext", "hasNextInt", "hasNextLine",
            "abs", "pow", "sqrt", "floor", "ceil", "round", "random", "log", "log10", "max", "min",
            "currentTimeMillis", "nanoTime", "getKey", "getValue", "getOrDefault", "containsKey", "keySet", "values",
            "entrySet", "iterator", "isDigit", "isLetter", "isLetterOrDigit", "isUpperCase", "isLowerCase",
            "toUpperCase", "toLowerCase", "getMessage", "intValue", "doubleValue", "booleanValue", "getClass",
            "getName", "close", "flush", "addLast", "addFirst", "removeFirst", "removeLast", "peekFirst", "peekLast",
            "pollFirst", "pollLast", "offerFirst", "offerLast", "first", "last", "getFirst", "getLast", "isBlank",
            "startsWith", "endsWith", "trim", "strip", "swap", "putIfAbsent", "clear", "name", "ordinal",
            "getNumericValue", "toString", "exit", "insert", "setCharAt", "deleteCharAt", "setLength", "signum",
            "floorDiv", "floorMod", "of", "asList", "emptyList", "list", "nextFloat", "printStackTrace", "sleep",
            "addElement", "elementAt", "firstKey", "lastKey", "compare", "reversed", "hasMoreTokens", "nextToken"));
    private static final Pattern HALF = Pattern.compile("/\\s*2\\b|>>>?\\s*1\\b");
    private static final String[] LEVEL = {"", "Low", "Medium", "High"};

    /** A cost: how the number of steps grows, and how the extra memory grows. */
    private record Cost(Big time, Big space) {
        static final Cost ONE = new Cost(Big.ONE, Big.ONE);

        Cost and(Cost o) {
            return new Cost(time.max(o.time), space.max(o.space));
        }
    }

    private record Info(Big time, Big space, boolean recursive) {
    }

    /** A finding while it is still being filled in. */
    private static final class F {
        String section;
        String kind;
        String title;
        Big order;
        int confidence = 3;
        List<Integer> lines = new ArrayList<>();
        int from;
        int to;
        String pattern;
        String explanation;
        String assumption;
        boolean auxiliary;
        boolean unknown;
        String owner;
    }

    /** How often one loop runs. */
    private static final class Iter {
        Big count = Big.N;
        boolean known = true;
        boolean constant;
        long fixed = -1;
        String var;
        String kind = "add";
        String how = "";
        String reason = "";
        boolean dependsOnOuter;
        boolean guess;
        boolean earlyExit;
        Set<String> limitNames = Set.of();
    }

    private enum Change { UP, DOWN, MULTIPLY, DIVIDE, REMAINDER, OTHER }

    private record Update(String var, Change change, boolean literalStep) {
    }

    private enum Shrink { SUBTRACT, DIVIDE, REMAINDER, PIVOT, NODE, UNKNOWN }

    /** What is known while one method is being analysed. */
    private final class Ctx {
        final String method;
        final List<String> params = new ArrayList<>();
        final Map<String, String> types = new HashMap<>();
        final Set<String> literal = new HashSet<>();
        final Set<String> mid = new HashSet<>();
        final Deque<Iter> loops = new ArrayDeque<>();
        final Map<String, F> collections = new HashMap<>();
        final Set<String> innerDepends = new HashSet<>();
        final List<MethodInvocationTree> selfCalls = new ArrayList<>();
        int selfCount;
        boolean selfInLoop;
        Big selfLoop = Big.ONE;
        long selfLoopFixed = -1;
        boolean growsPerCall;
        int inner;
        String pendingName;

        Ctx(String method) {
            this.method = method;
        }

        String type(String name) {
            String t = types.get(name);
            return t != null ? t : fieldTypes.getOrDefault(name, "");
        }

        Big loopProduct() {
            Big product = Big.ONE;
            for (Iter i : loops) {
                product = product.times(i.count);
            }
            return product;
        }

        boolean inUnknownLoop() {
            return loops.stream().anyMatch(i -> !i.known);
        }
    }

    private final String source;
    private CompilationUnitTree unit;
    private SourcePositions positions;
    private LineMap lineMap;
    private final Map<String, MethodTree> methods = new LinkedHashMap<>();
    private final Map<String, Info> done = new HashMap<>();
    private final Set<String> running = new LinkedHashSet<>();
    private final Set<String> called = new HashSet<>();
    private final Set<String> classNames = new HashSet<>();
    private final Map<String, String> fieldTypes = new HashMap<>();
    private final Set<String> constants = new HashSet<>();
    private final Map<String, F> fieldCollections = new HashMap<>();
    private final List<F> findings = new ArrayList<>();
    private final Set<String> assumptions = new LinkedHashSet<>();
    private final Set<String> observations = new LinkedHashSet<>();
    private final Set<String> undetermined = new LinkedHashSet<>();
    private final List<Integer> objectLines = new ArrayList<>();
    private final List<Integer> scalarLines = new ArrayList<>();
    private int confidence = 3;
    private boolean spaceUnknown;
    private boolean hasInput;
    private int loopCount;
    private int maxDepth;
    private int selfCallSites;

    Analyser(String source) {
        this.source = source;
    }

    // ---------------------------------------------------------------- entry

    Report run() {
        List<CompilerService.Problem> problems = parse();
        if (!problems.isEmpty()) {
            return new Report("COMPILE_ERROR", "Fix the compile errors first: complexity can only be analysed for a "
                    + "program that compiles.", problems, null, List.of(), List.of());
        }
        for (Tree type : unit.getTypeDecls()) {
            if (type instanceof ClassTree c) {
                collect(c);
            }
        }
        if (methods.isEmpty()) {
            return new Report("OK", "There are no methods with a body to analyse.", List.of(),
                    new Summary(Big.ONE.order(), Big.ONE.order(), Big.ONE.order(), "High", 0, 0, 0, 0,
                            List.of("The program has no methods, so there is nothing that could grow."), List.of(),
                            List.of()), List.of(), List.of());
        }

        Big time = Big.ONE;
        Big space = Big.ONE;
        boolean hasMain = methods.containsKey("main");
        if (hasMain) {
            Info main = method("main");
            time = main.time;
            space = main.space;
        } else {
            assumptions.add("There is no `main` method, so every method is analysed on its own and the largest result is reported.");
            for (String name : List.copyOf(methods.keySet())) {
                Info info = method(name);
                time = time.max(info.time);
                space = space.max(info.space);
            }
        }
        boolean timeKnown = undetermined.isEmpty();
        boolean spaceKnown = !spaceUnknown;
        int level = confidence;
        List<String> reasons = List.copyOf(undetermined);
        // methods that main never reaches are still explained, but they do not change the program's result
        for (String name : List.copyOf(methods.keySet())) {
            if (!done.containsKey(name)) {
                method(name);
                observations.add("`" + name + "` is never called from `main`, so it does not affect the overall result. "
                        + "It is still analysed below.");
            }
        }
        addSummaryFindings();

        Big total = hasInput ? space.max(Big.N) : space;
        for (F f : findings) {
            if (f.section.equals("space") && !f.auxiliary && f.order != null) {
                total = total.max(f.order);
            }
        }
        assumptions.add("`n` stands for the size of the input: the length of an array or string, or the value of a "
                + "number the code counts up to. Every such size is called n.");
        assumptions.add("The estimate is for the worst case and ignores constant factors, as Big-O always does.");
        if (maxDepth >= 2) {
            observations.add("Loops are nested " + maxDepth + " deep. Each extra level multiplies the work by the number "
                    + "of rounds of that loop.");
        }
        if (timeKnown && time.constant()) {
            observations.add("Nothing in this program grows with an input, so it always takes about the same number of steps.");
        }

        List<Finding> out = new ArrayList<>();
        int id = 0;
        for (F f : findings) {
            boolean dominant = f.order != null && !f.order.constant()
                    && (f.section.equals("time") ? timeKnown && f.order.compareTo(time) == 0
                    : f.auxiliary ? spaceKnown && f.order.compareTo(space) == 0 : f.order.compareTo(total) == 0);
            out.add(new Finding(id++, f.section, f.kind, f.title, f.unknown || f.order == null ? null : f.order.order(),
                    LEVEL[f.unknown ? 1 : f.confidence], f.lines, f.from, f.to, f.pattern, f.explanation, f.assumption,
                    f.auxiliary, dominant));
        }
        List<MethodResult> results = new ArrayList<>();
        for (Map.Entry<String, MethodTree> e : methods.entrySet()) {
            Info info = done.get(e.getKey());
            results.add(new MethodResult(e.getKey(), line(e.getValue()), endLine(e.getValue()), info.time.order(),
                    info.space.order(), info.recursive, !hasMain || e.getKey().equals("main") || called.contains(e.getKey())));
        }
        int allocations = (int) findings.stream().filter(f -> f.section.equals("space")
                && !Set.of("variables", "stack").contains(f.kind) && !f.title.startsWith("Parameter")).count();
        Summary summary = new Summary(timeKnown ? time.order() : null, spaceKnown ? space.order() : null,
                spaceKnown ? total.order() : null, LEVEL[timeKnown ? level : 1], loopCount, maxDepth, selfCallSites,
                allocations, List.copyOf(observations), List.copyOf(assumptions), reasons);
        String message = timeKnown ? "" : "The time complexity could not be determined reliably.";
        return new Report("OK", message, List.of(), summary, out, results);
    }

    private List<CompilerService.Problem> parse() {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            throw new IllegalStateException("No Java compiler found. Start the application with a JDK, not a JRE.");
        }
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        JavaFileObject file = new SimpleJavaFileObject(
                URI.create("string:///" + CompilerService.fileName(source)), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        try {
            JavacTask task = (JavacTask) javac.getTask(null, null, diagnostics,
                    List.of("-proc:none", "-cp", System.getProperty("java.io.tmpdir")), null, List.of(file));
            for (CompilationUnitTree u : task.parse()) {
                unit = u;
            }
            task.analyze();
            positions = Trees.instance(task).getSourcePositions();
            lineMap = unit == null ? null : unit.getLineMap();
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the program: " + e.getMessage(), e);
        }
        List<CompilerService.Problem> problems = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                problems.add(new CompilerService.Problem(d.getLineNumber(), d.getColumnNumber(),
                        d.getMessage(Locale.ENGLISH), CompilerService.hint(d.getCode())));
            }
        }
        if (unit == null && problems.isEmpty()) {
            problems.add(new CompilerService.Problem(1, 1, "The program could not be read.", null));
        }
        return problems;
    }

    private void collect(ClassTree c) {
        classNames.add(c.getSimpleName().toString());
        for (Tree member : c.getMembers()) {
            if (member instanceof MethodTree m && m.getReturnType() != null && m.getBody() != null) {
                if (methods.putIfAbsent(m.getName().toString(), m) != null) {
                    lower(2);
                    assumptions.add("There is more than one method called `" + m.getName() + "`. Only the first one is analysed.");
                }
            } else if (member instanceof VariableTree v) {
                String name = v.getName().toString();
                fieldTypes.put(name, text(v.getType()));
                if (v.getModifiers().getFlags().contains(Modifier.FINAL) && v.getInitializer() != null
                        && isConstant(v.getInitializer())) {
                    constants.add(name);
                }
            } else if (member instanceof ClassTree nested) {
                collect(nested);
            }
        }
    }

    // ---------------------------------------------------------------- methods and recursion

    private Info method(String name) {
        Info known = done.get(name);
        if (known != null) {
            return known;
        }
        MethodTree m = methods.get(name);
        running.add(name);
        Ctx c = new Ctx(name);
        boolean isMain = name.equals("main");
        for (VariableTree p : m.getParameters()) {
            String pn = p.getName().toString();
            String type = text(p.getType());
            c.params.add(pn);
            c.types.put(pn, type);
            if (!isMain && isData(type)) {
                hasInput = true;
                F f = add("space", "input", "Parameter `" + pn + "` of `" + name + "`", Big.N, line(p), line(p), line(p));
                f.explanation = "`" + pn + "` (" + type + ") is the data handed to the method. It has n items, so it takes "
                        + "O(n) memory, but that memory already existed before the call. It counts towards total space "
                        + "and not towards auxiliary (extra) space.";
                f.pattern = "Input data";
            }
        }
        Integer count = new SelfCalls(name).scan(m.getBody(), null);
        c.selfCount = count == null ? 0 : count;
        new TreeScanner<Void, Void>() {
            @Override
            public Void visitVariable(VariableTree v, Void p) {
                if (v.getInitializer() != null && HALF.matcher(text(v.getInitializer())).find()) {
                    c.mid.add(v.getName().toString());
                }
                return super.visitVariable(v, p);
            }

            @Override
            public Void visitAssignment(AssignmentTree a, Void p) {
                if (strip(a.getVariable()) instanceof IdentifierTree id && HALF.matcher(text(a.getExpression())).find()) {
                    c.mid.add(id.getName().toString());
                }
                return super.visitAssignment(a, p);
            }
        }.scan(m.getBody(), null);

        F recursion = null;
        if (c.selfCount > 0) {
            recursion = add("time", "recursion", "", null, line(m), line(m), endLine(m));
            recursion.owner = name;
        }
        Cost body = statement(m.getBody(), c);
        Big time = body.time;
        Big space = body.space;
        if (recursion != null) {
            Info solved = solve(m, c, body, recursion);
            time = solved.time;
            space = solved.space;
        }
        running.remove(name);
        Info info = new Info(time, space, c.selfCount > 0);
        done.put(name, info);
        return info;
    }

    /** Works out a recursive method from how many times it calls itself and how the problem shrinks. */
    private Info solve(MethodTree m, Ctx c, Cost body, F f) {
        String name = c.method;
        int a = c.selfCount;
        Big work = body.time;
        Set<Integer> callLines = new LinkedHashSet<>();
        Shrink shrink = null;
        for (MethodInvocationTree call : c.selfCalls) {
            callLines.add(line(call));
            Shrink s = shrink(call, c);
            if (shrink == null || s == Shrink.UNKNOWN) {
                shrink = s;
            } else if (shrink != s && shrink != Shrink.UNKNOWN) {
                shrink = shrink == Shrink.DIVIDE && s == Shrink.DIVIDE ? Shrink.DIVIDE
                        : s == Shrink.PIVOT || shrink == Shrink.PIVOT ? Shrink.PIVOT : Shrink.SUBTRACT;
                f.confidence = 2;
            }
        }
        f.lines = new ArrayList<>(callLines);
        String calls = a == 1 ? "once" : a == 2 ? "twice" : a + " times";
        f.title = "`" + name + "` calls itself " + (c.selfInLoop ? "inside a loop" : calls);
        String each = work.constant() ? "Apart from the recursive call" + (a == 1 ? "" : "s") + ", each call does a fixed "
                + "amount of work" : "Apart from the recursive call" + (a == 1 ? "" : "s") + ", each call does "
                + work.label() + " work";
        Big time;
        Big depth = Big.N;
        String text = methodText(m);
        boolean memo = a >= 2 && isMemoised(text, c);

        if (shrink == null || shrink == Shrink.UNKNOWN) {
            f.unknown = true;
            f.pattern = "Recursion";
            f.explanation = "`" + name + "` calls itself, but the analyser could not see how the problem gets smaller "
                    + "from one call to the next, so it cannot count the calls.";
            undetermined.add("How the recursion in `" + name + "` shrinks its problem is not clear (line "
                    + f.lines.get(0) + ").");
            spaceUnknown = true;
            return new Info(work, body.space, true);
        }
        if (memo) {
            time = Big.N.times(work);
            f.pattern = "Memoised recursion (dynamic programming)";
            f.confidence = 2;
            f.explanation = "`" + name + "` calls itself " + calls + ", but it stores each answer and returns the stored "
                    + "answer when the same problem comes up again. So each of the n different problems is solved only "
                    + "once. " + each + ", giving n × " + work.label() + " = " + time.label() + ".";
            f.assumption = "Assumes the stored answers are looked up before the recursive calls are made.";
            lower(2);
        } else if (c.selfInLoop) {
            depth = Big.N;
            if (c.selfLoop.constant()) {
                int base = c.selfLoopFixed >= 2 && c.selfLoopFixed <= 9 ? (int) c.selfLoopFixed : 2;
                time = Big.exponential(base);
                f.pattern = "Backtracking (a fixed number of choices at each step)";
                f.explanation = "Each call tries a fixed number of choices in a loop and calls itself for each one, with a "
                        + "problem that is one step smaller. The calls multiply at every level: about " + base
                        + "ⁿ calls in total.";
            } else {
                time = new Big(0, 0, Big.FACTORIAL).times(work.n() >= 1 ? new Big(work.n() - 1, work.log(), 0) : Big.ONE);
                f.pattern = "Backtracking (permutation shape)";
                f.explanation = "Each call loops over up to n choices and calls itself for each one, with a problem that "
                        + "is one step smaller. That gives n choices, then n − 1, then n − 2 and so on: "
                        + "n × (n − 1) × … × 1 = n! calls at the deepest level.";
            }
            f.confidence = 2;
            f.assumption = "Assumes every choice in the loop leads to a recursive call (no pruning).";
            lower(2);
        } else {
            switch (shrink) {
                case DIVIDE -> {
                    depth = Big.LOG;
                    if (a == 1) {
                        time = work.n() > 1e-9 ? work : work.times(Big.LOG);
                        f.pattern = "Halving recursion (binary-search shape)";
                        f.explanation = "Each call throws away about half of the problem and calls itself once on the "
                                + "rest. A problem of size n can only be halved about log₂ n times before nothing is left. "
                                + each + (work.n() > 1e-9 ? ", and that work also halves each time (n + n/2 + n/4 + … ≈ 2n), "
                                + "so the total is " + time.label() + "." : ", so the total is log n × " + work.label()
                                + " = " + time.label() + ".");
                    } else {
                        double critical = Math.log(a) / Math.log(2);
                        if (work.n() < critical - 1e-9) {
                            time = new Big(critical, 0, 0);
                        } else if (Math.abs(work.n() - critical) < 1e-9) {
                            time = new Big(critical, work.log() + 1, 0);
                        } else {
                            time = work;
                        }
                        f.pattern = a == 2 && work.compareTo(Big.N) == 0 ? "Divide and conquer (merge-sort shape)"
                                : "Divide and conquer";
                        f.explanation = "Each call splits the problem into halves and calls itself " + calls
                                + ", once for each part. There are about log₂ n levels of splitting before the parts "
                                + "have size 1. " + each + ". "
                                + (a == 2 && work.compareTo(Big.N) == 0 ? "Across one whole level that adds up to n, and "
                                + "n work on each of log n levels gives O(n log n)."
                                : "Adding the work of all levels gives " + time.label() + ".");
                    }
                }
                case REMAINDER -> {
                    depth = Big.LOG;
                    time = Big.LOG.times(work);
                    f.pattern = "Euclid's algorithm (remainder shrinks quickly)";
                    f.explanation = "Each call replaces a number by a remainder (`%`). Remainders shrink very fast: after "
                            + "two calls the number is less than half of what it was. So only about log n calls are "
                            + "needed.";
                }
                case PIVOT -> {
                    time = Big.N.times(work.max(Big.ONE));
                    f.pattern = "Partition recursion (quick-sort shape)";
                    f.confidence = 2;
                    f.explanation = "Each call splits the data around a position it has just computed and calls itself "
                            + calls + ", once for each side. In the worst case the split is as uneven as it can be (one "
                            + "side is empty), which gives n levels of calls. " + each + ", so the worst case is "
                            + time.label() + ".";
                    f.assumption = "Worst case. When the splits are even, as they usually are for quick sort, there are "
                            + "only log n levels and the total is O(n log n).";
                    lower(2);
                }
                case NODE -> {
                    time = Big.N.times(work);
                    f.pattern = a >= 2 ? "Tree traversal" : "Linked-structure traversal";
                    f.confidence = 2;
                    f.explanation = "Each call moves on to a neighbouring node (a child or the next node) and never comes "
                            + "back to one it has finished. So every one of the n nodes is visited once. " + each
                            + ", giving " + time.label() + ".";
                    f.assumption = "n is the number of nodes. Assumes the structure has no cycles.";
                    lower(2);
                }
                default -> {
                    if (a == 1) {
                        time = Big.N.times(work);
                        f.pattern = "Linear recursion";
                        f.explanation = "`" + name + "` calls itself once, with a problem that is a fixed amount smaller "
                                + "each time. So there are about n calls, one inside the other. " + each + ", giving n × "
                                + work.label() + " = " + time.label() + ".";
                    } else {
                        time = Big.exponential(a);
                        f.pattern = a == 2 ? "Branching recursion (Fibonacci shape)" : "Branching recursion";
                        f.explanation = "`" + name + "` calls itself " + calls + ", and each of those problems is only a "
                                + "little smaller. Every call therefore starts " + a + " more calls, so the number of "
                                + "calls multiplies by about " + a + " at each of the n levels: roughly " + a
                                + "ⁿ calls in total. Many of them solve the same small problem again and again.";
                        if (a == 2 && text.contains("- 2")) {
                            f.assumption = "O(2ⁿ) is the usual upper bound. Because the second call shrinks faster, the "
                                    + "exact growth is about 1.618ⁿ, which is still exponential.";
                        }
                    }
                }
            }
        }
        f.order = time;

        boolean hasBase = text.contains("if") || text.contains("?") || text.contains("switch");
        if (!hasBase) {
            observations.add("`" + name + "` has no visible base case (an `if` that stops the recursion). It may call "
                    + "itself until the stack overflows.");
        }
        Big space = shrink == Shrink.DIVIDE || shrink == Shrink.REMAINDER ? body.space.max(depth)
                : body.space.constant() ? depth : body.space.times(depth);
        if (c.growsPerCall) {
            space = space.max(memo || a == 1 ? Big.N : time);
        }
        F stack = add("space", "stack", "Call stack of `" + name + "`", depth, line(m), line(m), endLine(m));
        stack.lines = new ArrayList<>(callLines);
        stack.auxiliary = true;
        stack.pattern = "Recursion depth";
        stack.confidence = f.confidence;
        stack.explanation = "Every call that has not finished yet keeps its own stack frame with its parameters and "
                + "local variables. The longest chain of unfinished calls is about "
                + (depth.compareTo(Big.LOG) == 0 ? "log n" : "n") + " calls deep, so the call stack needs "
                + depth.label() + " extra memory" + (a >= 2 && depth.compareTo(Big.N) == 0
                ? ". Even though there are many calls in total, only one chain of them is alive at any moment." : ".");
        if (!body.space.constant() && shrink != Shrink.DIVIDE && shrink != Shrink.REMAINDER) {
            lower(2);
            observations.add("`" + name + "` allocates memory in every call while the earlier calls are still waiting, "
                    + "so those allocations add up across the " + depth.inside() + " levels.");
        }
        return new Info(time, space, true);
    }

    private boolean isMemoised(String text, Ctx c) {
        for (String p : c.params) {
            String q = Pattern.quote(p);
            if (Pattern.compile("(\\w+)\\s*\\[\\s*" + q + "\\s*\\]\\s*=[^=]").matcher(text).find()
                    && Pattern.compile("return\\s+\\w+\\s*\\[\\s*" + q + "\\s*\\]").matcher(text).find()) {
                return true;
            }
            if (Pattern.compile("\\.put\\(\\s*" + q + "\\s*,").matcher(text).find()
                    && Pattern.compile("\\.(get|containsKey)\\(\\s*" + q + "\\s*\\)").matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    private Shrink shrink(MethodInvocationTree call, Ctx c) {
        Shrink best = Shrink.UNKNOWN;
        for (ExpressionTree argument : call.getArguments()) {
            ExpressionTree e = strip(argument);
            Shrink s = Shrink.UNKNOWN;
            Set<String> names = identifiers(e);
            boolean usesMid = names.stream().anyMatch(c.mid::contains);
            if (e instanceof BinaryTree b) {
                boolean literalRight = isConstant(b.getRightOperand());
                ExpressionTree left = strip(b.getLeftOperand());
                boolean leftParam = left instanceof IdentifierTree id && c.params.contains(id.getName().toString());
                switch (b.getKind()) {
                    case DIVIDE, RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT -> s = literalRight ? Shrink.DIVIDE : Shrink.UNKNOWN;
                    case REMAINDER -> s = Shrink.REMAINDER;
                    case MINUS, PLUS -> {
                        if (usesMid) {
                            s = Shrink.DIVIDE;
                        } else if (literalRight && leftParam) {
                            s = Shrink.SUBTRACT;
                        } else if (literalRight && left instanceof IdentifierTree) {
                            s = Shrink.PIVOT;
                        } else if (b.getKind() == Tree.Kind.MINUS && !names.isEmpty()) {
                            s = Shrink.SUBTRACT;
                        }
                    }
                    default -> {
                    }
                }
            } else if (usesMid) {
                s = Shrink.DIVIDE;
            } else if (e instanceof MemberSelectTree ms && strip(ms.getExpression()) instanceof IdentifierTree id
                    && c.params.contains(id.getName().toString())) {
                s = Shrink.NODE;
            } else if (e instanceof MethodInvocationTree inner && text(inner).matches("(?s).*\\.(substring|subList)\\(.*")) {
                s = Shrink.SUBTRACT;
            }
            if (rank(s) > rank(best)) {
                best = s;
            }
        }
        return best;
    }

    private static int rank(Shrink s) {
        return switch (s) {
            case UNKNOWN -> 0;
            case NODE -> 1;
            case PIVOT -> 2;
            case SUBTRACT -> 3;
            case REMAINDER -> 4;
            case DIVIDE -> 5;
        };
    }

    /** Counts calls of a method to itself along the worst path: only one branch of an if can run. */
    private final class SelfCalls extends TreeScanner<Integer, Void> {
        private final String name;

        SelfCalls(String name) {
            this.name = name;
        }

        @Override
        public Integer reduce(Integer a, Integer b) {
            return (a == null ? 0 : a) + (b == null ? 0 : b);
        }

        private int of(Tree t) {
            Integer n = t == null ? null : scan(t, null);
            return n == null ? 0 : n;
        }

        @Override
        public Integer visitIf(IfTree t, Void p) {
            return of(t.getCondition()) + Math.max(of(t.getThenStatement()), of(t.getElseStatement()));
        }

        @Override
        public Integer visitConditionalExpression(ConditionalExpressionTree t, Void p) {
            return of(t.getCondition()) + Math.max(of(t.getTrueExpression()), of(t.getFalseExpression()));
        }

        @Override
        public Integer visitSwitch(SwitchTree t, Void p) {
            int most = 0;
            for (CaseTree k : t.getCases()) {
                most = Math.max(most, of(k));
            }
            return of(t.getExpression()) + most;
        }

        @Override
        public Integer visitBlock(BlockTree t, Void p) {
            return list(t.getStatements(), 0);
        }

        /** An if that always returns makes the rest of the block its else branch. */
        private int list(List<? extends StatementTree> statements, int from) {
            int total = 0;
            for (int i = from; i < statements.size(); i++) {
                StatementTree s = statements.get(i);
                if (s instanceof IfTree t && t.getElseStatement() == null && leaves(t.getThenStatement())) {
                    return total + of(t.getCondition())
                            + Math.max(of(t.getThenStatement()), list(statements, i + 1));
                }
                total += of(s);
            }
            return total;
        }

        @Override
        public Integer visitMethodInvocation(MethodInvocationTree t, Void p) {
            return (isSelf(t, name) ? 1 : 0) + reduce(super.visitMethodInvocation(t, p), 0);
        }

        @Override
        public Integer visitClass(ClassTree t, Void p) {
            return 0;
        }

        @Override
        public Integer visitLambdaExpression(LambdaExpressionTree t, Void p) {
            return 0;
        }
    }

    private static boolean leaves(StatementTree s) {
        if (s instanceof ReturnTree || s instanceof ThrowTree) {
            return true;
        }
        if (s instanceof BlockTree b && !b.getStatements().isEmpty()) {
            return leaves(b.getStatements().get(b.getStatements().size() - 1));
        }
        return false;
    }

    private boolean isSelf(MethodInvocationTree call, String name) {
        ExpressionTree select = call.getMethodSelect();
        if (select instanceof IdentifierTree id) {
            return id.getName().contentEquals(name);
        }
        if (select instanceof MemberSelectTree ms && ms.getIdentifier().contentEquals(name)) {
            return strip(ms.getExpression()) instanceof IdentifierTree r
                    && (r.getName().contentEquals("this") || classNames.contains(r.getName().toString()));
        }
        return false;
    }

    // ---------------------------------------------------------------- statements

    private Cost statement(StatementTree s, Ctx c) {
        if (s == null) {
            return Cost.ONE;
        }
        switch (s.getKind()) {
            case BLOCK:
                return block(((BlockTree) s).getStatements(), c);
            case FOR_LOOP, WHILE_LOOP, DO_WHILE_LOOP, ENHANCED_FOR_LOOP:
                return loop(s, c);
            case IF: {
                IfTree i = (IfTree) s;
                return expression(i.getCondition(), c).and(statement(i.getThenStatement(), c))
                        .and(statement(i.getElseStatement(), c));
            }
            case VARIABLE:
                return variable((VariableTree) s, c);
            case EXPRESSION_STATEMENT:
                return expression(((ExpressionStatementTree) s).getExpression(), c);
            case RETURN:
                return expression(((ReturnTree) s).getExpression(), c);
            case THROW:
                return expression(((ThrowTree) s).getExpression(), c);
            case SWITCH: {
                SwitchTree w = (SwitchTree) s;
                Cost cost = expression(w.getExpression(), c);
                for (CaseTree k : w.getCases()) {
                    if (k.getStatements() != null) {
                        cost = cost.and(block(k.getStatements(), c));
                    } else if (k.getBody() instanceof StatementTree body) {
                        cost = cost.and(statement(body, c));
                    } else if (k.getBody() instanceof ExpressionTree body) {
                        cost = cost.and(expression(body, c));
                    }
                }
                return cost;
            }
            case TRY: {
                TryTree t = (TryTree) s;
                Cost cost = statement(t.getBlock(), c);
                for (Tree r : t.getResources()) {
                    cost = cost.and(r instanceof StatementTree rs ? statement(rs, c)
                            : r instanceof ExpressionTree re ? expression(re, c) : Cost.ONE);
                }
                for (CatchTree k : t.getCatches()) {
                    cost = cost.and(statement(k.getBlock(), c));
                }
                return cost.and(statement(t.getFinallyBlock(), c));
            }
            case LABELED_STATEMENT:
                return statement(((LabeledStatementTree) s).getStatement(), c);
            case SYNCHRONIZED:
                return statement(((SynchronizedTree) s).getBlock(), c);
            default:
                return Cost.ONE;
        }
    }

    private Cost block(List<? extends StatementTree> statements, Ctx c) {
        Cost cost = Cost.ONE;
        List<F> loopsHere = new ArrayList<>();
        for (StatementTree s : statements) {
            int before = findings.size();
            Cost one = statement(s, c);
            cost = cost.and(one);
            if (isLoop(s) && findings.size() > before) {
                F f = findings.get(before);
                if (f.order != null && !f.order.constant() && !f.unknown) {
                    loopsHere.add(f);
                }
            }
        }
        if (loopsHere.size() >= 2) {
            Big most = Big.ONE;
            List<String> parts = new ArrayList<>();
            F seq = add("time", "sequential", "", null, loopsHere.get(0).from, loopsHere.get(0).from,
                    loopsHere.get(loopsHere.size() - 1).to);
            seq.lines.clear();
            for (F f : loopsHere) {
                most = most.max(f.order);
                parts.add(f.order.label());
                seq.lines.add(f.from);
            }
            seq.order = most;
            seq.title = loopsHere.size() + " loops one after another (lines "
                    + String.join(", ", seq.lines.stream().map(String::valueOf).toList()) + ")";
            seq.pattern = "Sequential loops";
            seq.explanation = "These loops are not inside each other: the second starts only after the first has "
                    + "finished. So their costs are added, not multiplied: " + String.join(" + ", parts)
                    + ". As n grows the largest term outgrows the others, so the sum is " + most.label() + ".";
        }
        return cost;
    }

    private static boolean isLoop(Tree s) {
        return s instanceof ForLoopTree || s instanceof WhileLoopTree || s instanceof DoWhileLoopTree
                || s instanceof EnhancedForLoopTree;
    }

    private Cost variable(VariableTree v, Ctx c) {
        String name = v.getName().toString();
        String type = text(v.getType());
        ExpressionTree init = v.getInitializer();
        if ((type.isEmpty() || type.equals("var")) && init != null && strip(init) instanceof NewClassTree n) {
            type = text(n.getIdentifier());
        }
        c.types.put(name, type);
        if (init != null && isConstant(init)) {
            c.literal.add(name);
        }
        if (!isData(type) && !COLLECTIONS.contains(base(type)) && !classNames.contains(base(type))) {
            scalarLines.add(line(v));
        }
        c.pendingName = name;
        Cost cost = expression(init, c);
        c.pendingName = null;
        return cost;
    }

    // ---------------------------------------------------------------- loops

    private Cost loop(StatementTree s, Ctx c) {
        loopCount++;
        F f = add("time", "loop", "", null, line(s), line(s), endLine(s));
        f.owner = c.method;
        Iter it;
        StatementTree body;
        Cost header = Cost.ONE;
        String word;
        if (s instanceof ForLoopTree t) {
            word = "for";
            for (StatementTree init : t.getInitializer()) {
                header = header.and(statement(init, c));
            }
            it = forIterations(t, c);
            body = t.getStatement();
        } else if (s instanceof EnhancedForLoopTree t) {
            word = "for-each";
            c.types.put(t.getVariable().getName().toString(), text(t.getVariable().getType()));
            it = new Iter();
            it.kind = "each";
            it.var = t.getVariable().getName().toString();
            it.how = "It visits every element of `" + text(t.getExpression()) + "` exactly once, so it runs n times, "
                    + "where n is the number of elements.";
            header = expression(t.getExpression(), c);
            body = t.getStatement();
        } else if (s instanceof WhileLoopTree t) {
            word = "while";
            it = whileIterations(t.getCondition(), t.getStatement(), c);
            body = t.getStatement();
        } else {
            DoWhileLoopTree t = (DoWhileLoopTree) s;
            word = "do-while";
            it = whileIterations(t.getCondition(), t.getStatement(), c);
            body = t.getStatement();
        }
        it.earlyExit = exitsEarly(body);
        ExpressionTree condition = s instanceof ForLoopTree t ? t.getCondition()
                : s instanceof WhileLoopTree t ? t.getCondition()
                : s instanceof DoWhileLoopTree t ? t.getCondition() : null;

        int saved = c.inner;
        c.inner = 0;
        c.loops.push(it);
        Cost inside = statement(body, c).and(expression(condition, c));
        if (s instanceof ForLoopTree t) {
            for (ExpressionStatementTree u : t.getUpdate()) {
                inside = inside.and(expression(u.getExpression(), c));
            }
        }
        c.loops.pop();
        int depth = (it.constant ? 0 : 1) + c.inner;
        boolean nested = c.inner > 0 && !it.constant;
        c.inner = Math.max(saved, depth);
        maxDepth = Math.max(maxDepth, depth);

        // 1 + 2 + 4 + ... + n is about 2n: a doubling outer loop does not multiply an inner loop bounded by it
        boolean geometric = it.known && !it.constant && it.kind.equals("multiply") && it.var != null
                && c.innerDepends.remove(it.var);
        Big total = geometric ? inside.time : it.count.times(inside.time);
        String title = "`" + word + "` loop on line " + line(s);
        f.title = title;
        if (!it.known) {
            f.unknown = true;
            f.pattern = "Unrecognised loop";
            f.explanation = "The analyser could not work out how many times this loop runs. " + it.reason;
            undetermined.add("The number of rounds of the `" + word + "` loop on line " + line(s) + " is not clear. "
                    + it.reason);
            return new Cost(total, inside.space);
        }
        f.order = total;
        StringBuilder why = new StringBuilder(it.how);
        if (it.constant) {
            why.append(inside.time.constant() ? " A fixed number of rounds, each doing a fixed amount of work, is O(1)."
                    : " Its body costs " + inside.time.label() + ", and repeating that a fixed number of times is still "
                    + inside.time.label() + ".");
            f.pattern = "Fixed number of rounds";
            if (inside.time.constant()) {
                f.assumption = "If the limit were an input n instead of a number written in the code, this loop would be O(n).";
            }
        } else if (geometric) {
            why.append(" The inner loop's limit is `").append(it.var).append("`, which doubles each round, so the inner "
                    + "loop does 1 + 2 + 4 + … + n ≈ 2n steps in total, not n in every round. The total is ")
                    .append(total.label()).append(".");
            f.pattern = "Doubling outer loop with a dependent inner loop";
        } else if (inside.time.constant()) {
            why.append(" Each round does a fixed amount of work, so the loop costs ").append(total.label()).append(".");
            f.pattern = pattern(s, it, false, c);
        } else {
            why.append(" Each round costs ").append(inside.time.label()).append(nested ? " because of the loop inside it"
                    : " because of the work it calls").append(". Rounds multiply the cost: ").append(it.count.inside())
                    .append(" × ").append(inside.time.inside()).append(" = ").append(total.label()).append(".");
            f.pattern = pattern(s, it, nested, c);
            if (nested) {
                f.kind = "nested";
            }
        }
        if (it.dependsOnOuter && it.kind.equals("add") && !it.constant) {
            why.append(" Its limit depends on the outer loop's variable, so it runs fewer times in some rounds "
                    + "(1 + 2 + … + n ≈ n²/2 steps for the pair). Big-O drops the ½, so the pair is still O(n²)-shaped.");
            Iter outer = c.loops.peek();
            if (outer != null && outer.var != null) {
                c.innerDepends.addAll(it.limitNames);
            }
        }
        if (it.earlyExit && !it.constant) {
            why.append(" It can stop early with `break` or `return`, so this is the worst case; in the best case it "
                    + "stops after the first round.");
        }
        if (it.guess) {
            f.confidence = 2;
            lower(2);
        }
        f.explanation = why.toString();
        return new Cost(total, inside.space);
    }

    private boolean exitsEarly(StatementTree body) {
        boolean[] found = {false};
        new TreeScanner<Void, Void>() {
            @Override
            public Void visitBreak(com.sun.source.tree.BreakTree t, Void p) {
                found[0] = true;
                return null;
            }

            @Override
            public Void visitReturn(ReturnTree t, Void p) {
                found[0] = true;
                return null;
            }

            @Override
            public Void visitForLoop(ForLoopTree t, Void p) {
                return null;
            }

            @Override
            public Void visitWhileLoop(WhileLoopTree t, Void p) {
                return null;
            }

            @Override
            public Void visitDoWhileLoop(DoWhileLoopTree t, Void p) {
                return null;
            }

            @Override
            public Void visitEnhancedForLoop(EnhancedForLoopTree t, Void p) {
                return null;
            }

            @Override
            public Void visitSwitch(SwitchTree t, Void p) {
                return null;
            }
        }.scan(body, null);
        return found[0];
    }

    private String pattern(StatementTree s, Iter it, boolean nested, Ctx c) {
        String text = text(s);
        if (it.kind.equals("search")) {
            return "Binary search (halves the range each round)";
        }
        if (it.kind.equals("pointers")) {
            return "Two pointers moving towards each other";
        }
        if (nested) {
            if (Pattern.compile("\\[\\s*(\\w+)\\s*\\]\\s*[<>]=?\\s*\\w+\\s*\\[\\s*\\1\\s*\\+\\s*1\\s*\\]").matcher(text).find()) {
                return "Bubble sort (compares neighbours and swaps them)";
            }
            if (Pattern.compile("\\[\\s*\\w+\\s*\\+\\s*1\\s*\\]\\s*=\\s*\\w+\\s*\\[\\s*\\w+\\s*\\]").matcher(text).find()) {
                return "Insertion sort (shifts larger items to the right)";
            }
            if (Pattern.compile("if\\s*\\([^)]*\\[[^)]*\\)\\s*\\{?\\s*\\w+\\s*=\\s*\\w+\\s*;").matcher(text).find()
                    && text.contains("[")) {
                return "Selection sort (finds the smallest remaining item each round)";
            }
            if (Pattern.compile("\\+=[^;]*\\*").matcher(text).find() && text.split("\\bfor\\b").length >= 4) {
                return "Triple nested loop (matrix-multiplication shape)";
            }
            return "Nested loops";
        }
        if (it.kind.equals("multiply")) {
            return "Loop variable multiplied or divided each round";
        }
        if (it.earlyExit && Pattern.compile("if\\s*\\([^)]*(==|\\.equals\\()").matcher(text).find()) {
            return "Linear search (checks each item until it finds a match)";
        }
        if (it.count.compareTo(Big.SQRT) == 0) {
            return "Loop up to the square root";
        }
        return "Single loop";
    }

    private Iter forIterations(ForLoopTree t, Ctx c) {
        ExpressionTree condition = strip(t.getCondition());
        Update update = null;
        Set<String> inCondition = identifiers(condition);
        for (ExpressionStatementTree u : t.getUpdate()) {
            Update parsed = update(u.getExpression());
            if (parsed != null && inCondition.contains(parsed.var)) {
                update = parsed;
                break;
            }
        }
        if (update == null || condition == null) {
            return whileIterations(condition, t.getStatement(), c);
        }
        String var = update.var;
        ExpressionTree init = null;
        for (StatementTree s : t.getInitializer()) {
            if (s instanceof VariableTree v && v.getName().contentEquals(var)) {
                init = v.getInitializer();
            } else if (s instanceof ExpressionStatementTree e && strip(e.getExpression()) instanceof AssignmentTree a
                    && strip(a.getVariable()) instanceof IdentifierTree id && id.getName().contentEquals(var)) {
                init = a.getExpression();
            }
        }
        boolean literalStart = init != null ? isConstant(init) : c.literal.contains(var);
        Iter it = fromComparison(condition, var, List.of(update), c, literalStart, init == null);
        if (it.known && init != null && !it.constant) {
            it.dependsOnOuter |= dependsOnLoops(identifiers(init), c);
        }
        if (it.constant && init != null) {
            Long from = number(init);
            Long to = boundNumber(condition, var);
            if (from != null && to != null && update.literalStep) {
                it.fixed = Math.abs(to - from) + (text(condition).contains("=") ? 1 : 0);
            }
        }
        return it;
    }

    private Iter whileIterations(ExpressionTree rawCondition, StatementTree body, Ctx c) {
        ExpressionTree condition = strip(rawCondition);
        Iter it = new Iter();
        if (condition == null || (condition instanceof LiteralTree l && Boolean.TRUE.equals(l.getValue()))) {
            it.known = false;
            it.reason = "It has no end condition and stops only through `break` or `return`.";
            return it;
        }
        String text = text(condition);
        if (text.matches("(?s).*\\.(hasNext\\w*|hasMoreTokens|hasMoreElements)\\(\\).*")) {
            it.kind = "each";
            it.guess = true;
            it.how = "It takes one item per round until there are none left, so it runs once for each of the n items.";
            return it;
        }
        if (text.contains("isEmpty()")) {
            it.known = false;
            it.reason = "It runs until a collection is empty, and how long that takes depends on how many items are "
                    + "added to the collection while the loop is running.";
            return it;
        }
        List<ExpressionTree> parts = new ArrayList<>();
        conjuncts(condition, parts);
        for (ExpressionTree part : parts) {
            if (part instanceof BinaryTree b && strip(b.getLeftOperand()) instanceof IdentifierTree l
                    && strip(b.getRightOperand()) instanceof IdentifierTree r && isComparison(b)) {
                String low = l.getName().toString();
                String high = r.getName().toString();
                String bodyText = text(body);
                boolean halves = HALF.matcher(bodyText).find();
                boolean movesToMid = false;
                for (String m : midVars(body)) {
                    String q = Pattern.quote(m);
                    if (Pattern.compile("\\b(" + Pattern.quote(low) + "|" + Pattern.quote(high) + ")\\s*=\\s*" + q + "\\b")
                            .matcher(bodyText).find()) {
                        movesToMid = true;
                    }
                }
                if (halves && movesToMid) {
                    it.count = Big.LOG;
                    it.kind = "search";
                    it.var = low;
                    it.how = "Each round looks at the middle of the range between `" + low + "` and `" + high
                            + "` and then keeps only one half of it. A range of n items can be halved only about "
                            + "log₂ n times before it is empty.";
                    return it;
                }
                List<Update> updates = updates(body, Set.of(low, high));
                boolean lowUp = updates.stream().anyMatch(u -> u.var.equals(low) && u.change == Change.UP);
                boolean highDown = updates.stream().anyMatch(u -> u.var.equals(high) && u.change == Change.DOWN);
                if (lowUp && highDown) {
                    it.kind = "pointers";
                    it.var = low;
                    it.how = "`" + low + "` moves up and `" + high + "` moves down until they meet. Together they cover "
                            + "the n positions once, so the loop runs about n/2 times, which is O(n).";
                    return it;
                }
            }
        }
        Set<String> names = identifiers(condition);
        List<Update> updates = updates(body, names);
        for (ExpressionTree part : parts) {
            if (!(part instanceof BinaryTree b) || !isComparison(b)) {
                continue;
            }
            for (String var : identifiers(part)) {
                List<Update> mine = updates.stream().filter(u -> u.var.equals(var)).toList();
                if (!mine.isEmpty()) {
                    return fromComparison(part, var, mine, c, c.literal.contains(var), true);
                }
            }
        }
        if (!updates.isEmpty()) {
            Update u = updates.get(0);
            Iter guess = fromComparison(null, u.var, updates.stream().filter(x -> x.var.equals(u.var)).toList(), c,
                    false, true);
            guess.guess = true;
            return guess;
        }
        it.known = false;
        it.reason = "The analyser could not see how the variables in its condition (`" + text + "`) change inside the loop.";
        return it;
    }

    private Set<String> midVars(StatementTree body) {
        Set<String> mids = new HashSet<>();
        new TreeScanner<Void, Void>() {
            @Override
            public Void visitVariable(VariableTree v, Void p) {
                if (v.getInitializer() != null && HALF.matcher(text(v.getInitializer())).find()) {
                    mids.add(v.getName().toString());
                }
                return super.visitVariable(v, p);
            }

            @Override
            public Void visitAssignment(AssignmentTree a, Void p) {
                if (strip(a.getVariable()) instanceof IdentifierTree id && HALF.matcher(text(a.getExpression())).find()) {
                    mids.add(id.getName().toString());
                }
                return super.visitAssignment(a, p);
            }
        }.scan(body, null);
        return mids;
    }

    /** Turns "var compared with a limit" plus the way var changes into a number of rounds. */
    private Iter fromComparison(ExpressionTree comparison, String var, List<Update> updates, Ctx c,
                                boolean literalStart, boolean startsOutside) {
        Iter it = new Iter();
        it.var = var;
        Set<Change> changes = new HashSet<>();
        boolean literalSteps = true;
        for (Update u : updates) {
            changes.add(u.change);
            literalSteps &= u.literalStep;
        }
        ExpressionTree limit = null;
        boolean squared = false;
        if (comparison instanceof BinaryTree b) {
            boolean left = identifiers(b.getLeftOperand()).contains(var);
            ExpressionTree mine = strip(left ? b.getLeftOperand() : b.getRightOperand());
            limit = strip(left ? b.getRightOperand() : b.getLeftOperand());
            squared = mine instanceof BinaryTree m && m.getKind() == Tree.Kind.MULTIPLY
                    && text(m.getLeftOperand()).equals(text(m.getRightOperand()));
        }
        String limitText = limit == null ? "its limit" : "`" + text(limit) + "`";
        boolean literalLimit = limit != null && isConstant(limit);
        if (limit != null) {
            it.limitNames = identifiers(limit);
            it.dependsOnOuter = dependsOnLoops(it.limitNames, c);
        }
        if (changes.contains(Change.OTHER) || (changes.size() > 1
                && !(changes.equals(Set.of(Change.DIVIDE, Change.REMAINDER))))) {
            it.known = false;
            it.reason = "`" + var + "` changes in more than one way inside the loop, so the number of rounds cannot be "
                    + "read from the code.";
            return it;
        }
        Change change = changes.iterator().next();
        boolean grows = change == Change.UP || change == Change.MULTIPLY;
        // a counter that starts at a written number and climbs to a written number runs a fixed number of times
        it.constant = literalLimit && literalStart && (!startsOutside || grows);
        switch (change) {
            case UP, DOWN -> {
                it.kind = "add";
                if (!literalSteps) {
                    it.guess = true;
                }
                String limitName = limit == null ? "" : text(limit);
                if (squared || limitName.contains("sqrt")) {
                    it.count = Big.SQRT;
                    it.how = "`" + var + "` goes up by a fixed step, and the loop stops when `" + var + " * " + var
                            + "` passes the limit, which happens at about √n. So it runs about √n times.";
                } else {
                    it.how = "`" + var + "` goes " + (change == Change.UP ? "up" : "down") + " by a fixed step each round"
                            + " until it reaches " + limitText + ", so the number of rounds grows in step with n.";
                }
            }
            case MULTIPLY, DIVIDE, REMAINDER -> {
                it.kind = "multiply";
                it.count = Big.LOG;
                if (!literalSteps && change != Change.REMAINDER) {
                    it.guess = true;
                }
                it.how = change == Change.MULTIPLY
                        ? "`" + var + "` is multiplied each round, so it races towards " + limitText + ": 1, 2, 4, 8, … "
                        + "reaches n after only about log₂ n rounds."
                        : change == Change.DIVIDE
                        ? "`" + var + "` is divided each round, so it shrinks very quickly: n, n/2, n/4, … reaches the "
                        + "end after only about log n rounds."
                        : "`" + var + "` is replaced by a remainder (`%`) each round, which shrinks it very quickly, so "
                        + "only about log n rounds are needed.";
            }
            default -> {
            }
        }
        if (it.constant) {
            it.count = Big.ONE;
            it.how = "Both the start and the limit of `" + var + "` are numbers written in the code, so the loop runs the "
                    + "same fixed number of times no matter what the input is.";
        }
        return it;
    }

    private boolean dependsOnLoops(Set<String> names, Ctx c) {
        for (Iter outer : c.loops) {
            if (outer.var != null && names.contains(outer.var)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isComparison(BinaryTree b) {
        return switch (b.getKind()) {
            case LESS_THAN, LESS_THAN_EQUAL, GREATER_THAN, GREATER_THAN_EQUAL, NOT_EQUAL_TO -> true;
            default -> false;
        };
    }

    private void conjuncts(ExpressionTree e, List<ExpressionTree> out) {
        e = strip(e);
        if (e instanceof BinaryTree b && b.getKind() == Tree.Kind.CONDITIONAL_AND) {
            conjuncts(b.getLeftOperand(), out);
            conjuncts(b.getRightOperand(), out);
        } else if (e != null) {
            out.add(e);
        }
    }

    private Update update(ExpressionTree raw) {
        ExpressionTree e = strip(raw);
        if (e instanceof UnaryTree u && strip(u.getExpression()) instanceof IdentifierTree id) {
            return switch (u.getKind()) {
                case POSTFIX_INCREMENT, PREFIX_INCREMENT -> new Update(id.getName().toString(), Change.UP, true);
                case POSTFIX_DECREMENT, PREFIX_DECREMENT -> new Update(id.getName().toString(), Change.DOWN, true);
                default -> null;
            };
        }
        if (e instanceof CompoundAssignmentTree a && strip(a.getVariable()) instanceof IdentifierTree id) {
            boolean literal = isConstant(a.getExpression());
            Change change = switch (a.getKind()) {
                case PLUS_ASSIGNMENT -> Change.UP;
                case MINUS_ASSIGNMENT -> Change.DOWN;
                case MULTIPLY_ASSIGNMENT, LEFT_SHIFT_ASSIGNMENT -> Change.MULTIPLY;
                case DIVIDE_ASSIGNMENT, RIGHT_SHIFT_ASSIGNMENT, UNSIGNED_RIGHT_SHIFT_ASSIGNMENT -> Change.DIVIDE;
                case REMAINDER_ASSIGNMENT -> Change.REMAINDER;
                default -> Change.OTHER;
            };
            return new Update(id.getName().toString(), change, literal);
        }
        if (e instanceof AssignmentTree a && strip(a.getVariable()) instanceof IdentifierTree id) {
            String var = id.getName().toString();
            ExpressionTree value = strip(a.getExpression());
            if (!identifiers(value).contains(var)) {
                // "b = a % b" style, or a plain reassignment
                if (value instanceof BinaryTree b && b.getKind() == Tree.Kind.REMAINDER) {
                    return new Update(var, Change.REMAINDER, true);
                }
                return null;
            }
            if (value instanceof BinaryTree b) {
                boolean leftIsVar = strip(b.getLeftOperand()) instanceof IdentifierTree l && l.getName().contentEquals(var);
                boolean rightIsVar = strip(b.getRightOperand()) instanceof IdentifierTree r && r.getName().contentEquals(var);
                ExpressionTree other = leftIsVar ? b.getRightOperand() : b.getLeftOperand();
                boolean literal = isConstant(other);
                if (leftIsVar || rightIsVar) {
                    switch (b.getKind()) {
                        case PLUS:
                            return new Update(var, Change.UP, literal);
                        case MINUS:
                            return leftIsVar ? new Update(var, Change.DOWN, literal) : new Update(var, Change.OTHER, false);
                        case MULTIPLY:
                            return new Update(var, Change.MULTIPLY, literal);
                        case LEFT_SHIFT:
                            return leftIsVar ? new Update(var, Change.MULTIPLY, literal) : new Update(var, Change.OTHER, false);
                        case DIVIDE, RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT:
                            return leftIsVar ? new Update(var, Change.DIVIDE, literal) : new Update(var, Change.OTHER, false);
                        case REMAINDER:
                            return new Update(var, Change.REMAINDER, true);
                        default:
                            break;
                    }
                }
            }
            return new Update(var, Change.OTHER, false);
        }
        return null;
    }

    /** Every change made inside a loop body to one of the given variables. Nested loops are included. */
    private List<Update> updates(StatementTree body, Set<String> vars) {
        List<Update> found = new ArrayList<>();
        new TreeScanner<Void, Void>() {
            private void consider(ExpressionTree e) {
                Update u = update(e);
                if (u != null && vars.contains(u.var)) {
                    found.add(u);
                }
            }

            @Override
            public Void visitUnary(UnaryTree t, Void p) {
                consider(t);
                return super.visitUnary(t, p);
            }

            @Override
            public Void visitCompoundAssignment(CompoundAssignmentTree t, Void p) {
                consider(t);
                return super.visitCompoundAssignment(t, p);
            }

            @Override
            public Void visitAssignment(AssignmentTree t, Void p) {
                consider(t);
                return super.visitAssignment(t, p);
            }
        }.scan(body, null);
        return found;
    }

    // ---------------------------------------------------------------- expressions

    private Cost expression(ExpressionTree e, Ctx c) {
        if (e == null) {
            return Cost.ONE;
        }
        Expressions scanner = new Expressions(c);
        scanner.scan(e, null);
        return new Cost(scanner.time, scanner.space);
    }

    private final class Expressions extends TreeScanner<Void, Void> {
        private final Ctx c;
        private Big time = Big.ONE;
        private Big space = Big.ONE;
        private int arrayDepth;

        Expressions(Ctx c) {
            this.c = c;
        }

        @Override
        public Void visitMethodInvocation(MethodInvocationTree node, Void p) {
            String pending = c.pendingName;
            c.pendingName = null;
            super.visitMethodInvocation(node, p);
            c.pendingName = pending;
            ExpressionTree select = node.getMethodSelect();
            String name;
            ExpressionTree receiver = null;
            if (select instanceof IdentifierTree id) {
                name = id.getName().toString();
            } else if (select instanceof MemberSelectTree ms) {
                name = ms.getIdentifier().toString();
                receiver = strip(ms.getExpression());
            } else {
                return null;
            }
            boolean own = receiver == null
                    || (receiver instanceof IdentifierTree r && (r.getName().contentEquals("this")
                    || classNames.contains(r.getName().toString())
                    || classNames.contains(base(c.type(r.getName().toString())))))
                    || (receiver instanceof NewClassTree n && classNames.contains(base(text(n.getIdentifier()))));
            if (own && methods.containsKey(name)) {
                userCall(node, name);
            } else {
                libraryCall(node, name, receiver);
            }
            return null;
        }

        private void userCall(MethodInvocationTree node, String name) {
            if (name.equals(c.method)) {
                c.selfCalls.add(node);
                selfCallSites++;
                if (!c.loops.isEmpty()) {
                    c.selfInLoop = true;
                    c.selfLoop = c.loopProduct();
                    c.selfLoopFixed = c.loops.peek().fixed;
                }
                return;
            }
            if (running.contains(name)) {
                undetermined.add("`" + c.method + "` and `" + name + "` call each other in a cycle (line " + line(node)
                        + "). The analyser only solves methods that call themselves directly.");
                spaceUnknown = true;
                return;
            }
            called.add(name);
            Info info = method(name);
            time = time.max(info.time);
            space = space.max(info.space);
            if (!info.time.constant()) {
                F f = add("time", "call", "Call to `" + name + "()` on line " + line(node), info.time, line(node),
                        line(node), line(node));
                f.owner = c.method;
                f.pattern = "Method call";
                f.explanation = "`" + name + "` costs " + info.time.label() + " every time it is called (see the analysis of `"
                        + name + "` itself). That cost becomes part of `" + c.method + "`"
                        + (c.loops.isEmpty() ? "." : ", and because the call is inside a loop it is paid again in every round.");
                if (!node.getArguments().isEmpty() && node.getArguments().stream().allMatch(Analyser.this::isConstant)) {
                    f.assumption = "Here the arguments are fixed numbers, so this particular run always takes the same "
                            + "time. The result describes how `" + name + "` grows when its argument n grows.";
                }
            }
        }

        private void libraryCall(MethodInvocationTree node, String name, ExpressionTree receiver) {
            String receiverText = receiver == null ? "" : text(receiver);
            String type = receiver instanceof IdentifierTree r ? base(c.type(r.getName().toString())) : "";
            int arguments = node.getArguments().size();
            Big cost = Big.ONE;
            Big memory = Big.ONE;
            String why = null;
            boolean guess = false;
            boolean known = true;
            if (name.equals("sort") || name.equals("parallelSort")) {
                cost = new Big(1, 1, 0);
                memory = receiverText.equals("Arrays") ? Big.LOG : Big.N;
                why = "Java's built-in sort needs about n log n comparisons to sort n items.";
            } else if (name.equals("binarySearch")) {
                cost = Big.LOG;
                why = "The built-in binary search halves the range it looks at in every step.";
            } else if (SORTED.contains(type) && Set.of("add", "offer", "poll", "put", "get", "remove", "contains",
                    "containsKey").contains(name)) {
                cost = Big.LOG;
                why = "A " + type + " keeps its items ordered in a tree, so this operation takes about log n steps.";
            } else if (Set.of("contains", "indexOf", "lastIndexOf", "remove").contains(name)) {
                if (HASHED.contains(type)) {
                    why = null;
                } else if (Set.of("Stack", "ArrayDeque", "Queue", "Deque").contains(type) && arguments == 0) {
                    why = null;
                } else {
                    cost = Big.N;
                    guess = type.isEmpty();
                    why = "`" + name + "` has to look through the items one by one, which takes up to n steps.";
                }
            } else if (name.equals("add") && arguments == 2 && !HASHED.contains(type)) {
                cost = Big.N;
                why = "Inserting in the middle of a list moves every later item one place along.";
            } else if (name.equals("get") && type.equals("LinkedList")) {
                cost = Big.N;
                why = "A LinkedList has to walk from its start to reach position i.";
            } else if (LINEAR_CALLS.contains(name) || (Set.of("toString", "equals", "hashCode", "asList").contains(name)
                    && receiverText.equals("Arrays") && !name.equals("asList"))
                    || (name.equals("reverse") && !receiverText.equals("Integer"))
                    || (Set.of("max", "min", "sum").contains(name) && receiverText.equals("Collections"))) {
                cost = Big.N;
                why = "`" + name + "` touches every one of the n items once.";
                if (COPYING_CALLS.contains(name)) {
                    memory = Big.N;
                }
            } else if (!CHEAP_CALLS.contains(name)) {
                known = false;
            }
            if (!known) {
                lower(2);
                assumptions.add("`" + name + "()` is a library method the analyser has no rule for. It is counted as one step.");
            }
            if (guess) {
                lower(2);
            }
            if (!cost.constant()) {
                time = time.max(cost);
                F f = add("time", "library", "`" + shorten(text(node)) + "` on line " + line(node), cost, line(node),
                        line(node), line(node));
                f.owner = c.method;
                f.pattern = "Library method";
                f.explanation = why + (c.loops.isEmpty() ? "" : " Because the call is inside a loop, this cost is paid in every round.");
                if (guess) {
                    f.confidence = 2;
                    f.assumption = "The type of `" + receiverText + "` is not visible here, so it is treated as a list or string.";
                }
            }
            if (!memory.constant()) {
                space = space.max(memory);
                F f = add("space", "library", "`" + shorten(text(node)) + "` on line " + line(node), memory, line(node),
                        line(node), line(node));
                f.auxiliary = true;
                f.pattern = name.equals("sort") ? "Sorting workspace" : "Copy of the data";
                f.explanation = name.equals("sort") || name.equals("parallelSort")
                        ? (receiverText.equals("Arrays")
                        ? "Sorting an array of numbers in place needs only a small stack of about log n entries."
                        : "Sorting a list of objects uses a temporary copy of up to n items while it merges.")
                        : "`" + name + "` builds a new array or string holding a copy of the items, so it needs extra "
                        + "memory in proportion to n.";
                if (name.equals("sort")) {
                    f.assumption = "Based on how the JDK implements this sort; the exact amount depends on the element type.";
                }
            }
            // a collection that is added to inside a loop grows with the number of rounds
            if (GROW.contains(name) && receiver instanceof IdentifierTree r) {
                String var = r.getName().toString();
                F collection = c.collections.get(var);
                if (collection == null && COLLECTIONS.contains(type)) {
                    collection = fieldCollections.computeIfAbsent(var, k -> {
                        F f = add("space", "collection", "`" + var + "` (" + c.type(var) + ")", Big.ONE, line(node),
                                line(node), line(node));
                        f.auxiliary = !c.params.contains(var);
                        f.pattern = "Collection";
                        f.explanation = "Nothing adds to it inside a loop, so it holds a fixed number of items.";
                        return f;
                    });
                }
                if (collection != null) {
                    Big growth = c.loopProduct();
                    if (c.inUnknownLoop()) {
                        spaceUnknown = true;
                    }
                    if (c.selfCount > 0) {
                        c.growsPerCall = true;
                        growth = growth.max(Big.N);
                        if (collection.order.compareTo(growth) < 0) {
                            collection.order = growth;
                            collection.confidence = 2;
                            collection.explanation = "An item is added in every recursive call, so it grows with the number "
                                    + "of calls.";
                        }
                    } else if (!growth.constant() && collection.order.compareTo(growth) < 0) {
                        collection.order = growth;
                        collection.explanation = "`" + var + "." + name + "(…)` on line " + line(node) + " runs inside a loop "
                                + "that goes round " + growth.inside() + " times, so it can end up holding that many items: "
                                + growth.label() + " memory.";
                    }
                    if (!collection.lines.contains(line(node))) {
                        collection.lines.add(line(node));
                    }
                    if (collection.auxiliary) {
                        space = space.max(collection.order);
                    }
                }
            }
        }

        @Override
        public Void visitNewArray(NewArrayTree node, Void p) {
            boolean outermost = arrayDepth == 0;
            arrayDepth++;
            super.visitNewArray(node, p);
            arrayDepth--;
            if (!outermost) {
                return null;
            }
            String code = shorten(text(node));
            if (!node.getDimensions().isEmpty()) {
                Big size = Big.ONE;
                for (ExpressionTree d : node.getDimensions()) {
                    size = size.times(isConstant(d) ? Big.ONE : Big.N);
                }
                time = time.max(size);
                space = space.max(size);
                F f = add("space", "array", "`" + code + "` on line " + line(node), size, line(node), line(node), line(node));
                f.auxiliary = true;
                f.pattern = node.getDimensions().size() > 1 ? "Array with " + node.getDimensions().size() + " dimensions"
                        : "Array";
                f.explanation = size.constant() ? "Its size is a number written in the code, so it always takes the same "
                        + "fixed amount of memory."
                        : node.getDimensions().size() > 1
                        ? "It has a slot for every combination of its " + node.getDimensions().size()
                        + " sizes, so its memory grows as " + size.label() + "."
                        : "It has one slot for each of the n items, so its memory grows in step with the input.";
                if (!c.loops.isEmpty() && !size.constant()) {
                    f.assumption = "It is created inside a loop. Earlier arrays are counted as thrown away, so only one "
                            + "is alive at a time.";
                }
            } else if (node.getInitializers() != null) {
                int items = node.getInitializers().size();
                F f = add("space", c.method.equals("main") ? "input" : "array", "`" + code + "` on line " + line(node),
                        c.method.equals("main") ? Big.N : Big.ONE, line(node), line(node), line(node));
                if (c.method.equals("main")) {
                    hasInput = true;
                    f.pattern = "Input data";
                    f.explanation = "This list of " + items + " values is the data the program works on. It is treated "
                            + "as the input of size n: it counts towards total space, not towards auxiliary space.";
                    f.assumption = "Here n happens to be " + items + ". The analysis describes what happens as this list gets longer.";
                } else {
                    f.auxiliary = true;
                    f.pattern = "Array";
                    f.explanation = "It holds a fixed list of " + items + " values written in the code.";
                }
            }
            return null;
        }

        @Override
        public Void visitNewClass(NewClassTree node, Void p) {
            String pending = c.pendingName;
            c.pendingName = null;
            super.visitNewClass(node, p);
            String type = base(text(node.getIdentifier()));
            if (COLLECTIONS.contains(type)) {
                boolean copies = node.getArguments().size() == 1 && !isConstant(node.getArguments().get(0))
                        && !isIntLike(node.getArguments().get(0), c);
                Big size = copies ? Big.N : Big.ONE;
                time = time.max(size);
                space = space.max(size);
                String title = pending != null ? "`" + pending + "` (" + type + ") on line " + line(node)
                        : "`new " + type + "` on line " + line(node);
                F f = add("space", "collection", title, size, line(node), line(node), line(node));
                f.auxiliary = true;
                f.pattern = type.startsWith("String") ? "Text buffer" : "Collection";
                f.explanation = copies ? "It is created as a copy of another collection, so it starts with n items."
                        : "It starts empty, and nothing adds to it inside a loop, so it holds a fixed number of items.";
                if (pending != null) {
                    c.collections.put(pending, f);
                }
            } else {
                objectLines.add(line(node));
            }
            return null;
        }

        @Override
        public Void visitAssignment(AssignmentTree node, Void p) {
            ExpressionTree target = strip(node.getVariable());
            if (target instanceof IdentifierTree id) {
                c.pendingName = id.getName().toString();
            }
            super.visitAssignment(node, p);
            c.pendingName = null;
            if (strip(node.getExpression()) instanceof NewClassTree n && !COLLECTIONS.contains(base(text(n.getIdentifier())))
                    && (target instanceof MemberSelectTree || target instanceof ArrayAccessTree)) {
                Big growth = c.loopProduct();
                if (!growth.constant()) {
                    space = space.max(growth);
                    F f = add("space", "object", "Objects created in a loop on line " + line(node), growth, line(node),
                            line(node), line(node));
                    f.auxiliary = true;
                    f.pattern = "Objects kept in a structure";
                    f.explanation = "A new object is created in each of the " + growth.inside() + " rounds and stored in `"
                            + shorten(text(target)) + "`, so all of them stay in memory: " + growth.label() + ".";
                }
            }
            return null;
        }

        @Override
        public Void visitCompoundAssignment(CompoundAssignmentTree node, Void p) {
            super.visitCompoundAssignment(node, p);
            if (node.getKind() == Tree.Kind.PLUS_ASSIGNMENT && strip(node.getVariable()) instanceof IdentifierTree id
                    && base(c.type(id.getName().toString())).equals("String")) {
                Big growth = c.loopProduct();
                if (!growth.constant()) {
                    space = space.max(growth);
                    F f = add("space", "string", "String `" + id.getName() + "` grows on line " + line(node), growth,
                            line(node), line(node), line(node));
                    f.auxiliary = true;
                    f.pattern = "String built in a loop";
                    f.explanation = "Text is added to `" + id.getName() + "` in each of the " + growth.inside()
                            + " rounds, so the string grows to about that many pieces.";
                    observations.add("`" + id.getName() + " += …` in a loop (line " + line(node) + ") copies the whole string "
                            + "each time. It is counted as one step here; with long strings a `StringBuilder` avoids the "
                            + "hidden copying.");
                }
            }
            return null;
        }

        @Override
        public Void visitLambdaExpression(LambdaExpressionTree node, Void p) {
            lower(2);
            assumptions.add("Lambda expressions are counted as if their body ran once for each item.");
            if (node.getBody() instanceof StatementTree body) {
                Cost inner = statement(body, c);
                time = time.max(inner.time);
                space = space.max(inner.space);
                return null;
            }
            return super.visitLambdaExpression(node, p);
        }

        @Override
        public Void visitClass(ClassTree node, Void p) {
            return null;
        }
    }

    private boolean isIntLike(ExpressionTree e, Ctx c) {
        ExpressionTree s = strip(e);
        if (s instanceof IdentifierTree id) {
            String t = c.type(id.getName().toString());
            return Set.of("int", "long", "short", "byte", "Integer", "Long").contains(t);
        }
        return s instanceof BinaryTree || text(s).endsWith(".length") || text(s).endsWith("size()")
                || text(s).endsWith("length()");
    }

    // ---------------------------------------------------------------- shared findings and helpers

    private void addSummaryFindings() {
        if (!scalarLines.isEmpty()) {
            F f = add("space", "variables", scalarLines.size() + " simple variable" + (scalarLines.size() == 1 ? "" : "s"),
                    Big.ONE, scalarLines.get(0), scalarLines.get(0), scalarLines.get(0));
            f.lines = new ArrayList<>(new LinkedHashSet<>(scalarLines));
            f.auxiliary = true;
            f.pattern = "Local variables";
            f.explanation = "Numbers, booleans, characters and single references each take a small fixed amount of memory. "
                    + "Their count is fixed by the code and does not grow with the input, so together they are O(1).";
        }
        if (!objectLines.isEmpty()) {
            F f = add("space", "object", objectLines.size() + " object" + (objectLines.size() == 1 ? "" : "s")
                    + " created with `new`", Big.ONE, objectLines.get(0), objectLines.get(0), objectLines.get(0));
            f.lines = new ArrayList<>(new LinkedHashSet<>(objectLines));
            f.auxiliary = true;
            f.pattern = "Objects";
            f.explanation = "Each object takes a fixed amount of heap memory for its fields. An object created in a loop "
                    + "and not stored anywhere becomes garbage before the next one is made, so these do not add up.";
        }
    }

    private F add(String section, String kind, String title, Big order, int key, int from, int to) {
        F f = new F();
        f.section = section;
        f.kind = kind;
        f.title = title;
        f.order = order;
        f.lines.add(key);
        f.from = from;
        f.to = to;
        f.auxiliary = false;
        findings.add(f);
        return f;
    }

    private void lower(int level) {
        confidence = Math.min(confidence, level);
    }

    private static boolean isData(String type) {
        String b = base(type);
        return type.contains("[") || b.equals("String") || COLLECTIONS.contains(b);
    }

    private static String base(String type) {
        if (type == null) {
            return "";
        }
        String t = type.replaceAll("<.*", "").replace("[", "").replace("]", "").replace("...", "").trim();
        int dot = t.lastIndexOf('.');
        return dot >= 0 ? t.substring(dot + 1) : t;
    }

    private static String shorten(String code) {
        String one = code.replaceAll("\\s+", " ");
        return one.length() > 46 ? one.substring(0, 43) + "…" : one;
    }

    private static ExpressionTree strip(ExpressionTree e) {
        while (true) {
            if (e instanceof ParenthesizedTree p) {
                e = p.getExpression();
            } else if (e instanceof TypeCastTree t) {
                e = t.getExpression();
            } else {
                return e;
            }
        }
    }

    /** True for a number written in the code, or arithmetic on such numbers and named constants. */
    private boolean isConstant(ExpressionTree raw) {
        ExpressionTree e = strip(raw);
        if (e instanceof LiteralTree l) {
            return l.getValue() instanceof Number || l.getValue() instanceof Character;
        }
        if (e instanceof UnaryTree u) {
            return (u.getKind() == Tree.Kind.UNARY_MINUS || u.getKind() == Tree.Kind.UNARY_PLUS)
                    && isConstant(u.getExpression());
        }
        if (e instanceof BinaryTree b) {
            return isConstant(b.getLeftOperand()) && isConstant(b.getRightOperand());
        }
        return e instanceof IdentifierTree id && constants.contains(id.getName().toString());
    }

    private Long number(ExpressionTree raw) {
        ExpressionTree e = strip(raw);
        return e instanceof LiteralTree l && l.getValue() instanceof Integer i ? Long.valueOf(i) : null;
    }

    private Long boundNumber(ExpressionTree condition, String var) {
        if (strip(condition) instanceof BinaryTree b) {
            boolean left = identifiers(b.getLeftOperand()).contains(var);
            return number(left ? b.getRightOperand() : b.getLeftOperand());
        }
        return null;
    }

    private Set<String> identifiers(Tree tree) {
        Set<String> names = new LinkedHashSet<>();
        if (tree != null) {
            new TreeScanner<Void, Void>() {
                @Override
                public Void visitIdentifier(IdentifierTree id, Void p) {
                    names.add(id.getName().toString());
                    return null;
                }
            }.scan(tree, null);
        }
        return names;
    }

    private String methodText(MethodTree m) {
        return text(m.getBody());
    }

    private String text(Tree tree) {
        if (tree == null) {
            return "";
        }
        long start = positions.getStartPosition(unit, tree);
        long end = positions.getEndPosition(unit, tree);
        if (start < 0 || end < start || end > source.length()) {
            return tree.toString();
        }
        return source.substring((int) start, (int) end);
    }

    private int line(Tree tree) {
        long start = positions.getStartPosition(unit, tree);
        return start < 0 ? 0 : (int) lineMap.getLineNumber(start);
    }

    private int endLine(Tree tree) {
        long end = positions.getEndPosition(unit, tree);
        return end < 0 ? line(tree) : (int) lineMap.getLineNumber(Math.max(0, end - 1));
    }
}
