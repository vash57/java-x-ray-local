package com.javaxray.trace;

import com.javaxray.runner.Limits;
import com.javaxray.trace.Trace.ClassLoad;
import com.javaxray.trace.Trace.Frame;
import com.javaxray.trace.Trace.HeapObject;
import com.javaxray.trace.Trace.Step;
import com.javaxray.trace.Trace.StepType;
import com.javaxray.trace.Trace.Val;
import com.javaxray.trace.Trace.Var;
import com.sun.jdi.AbsentInformationException;
import com.sun.jdi.ArrayReference;
import com.sun.jdi.Bootstrap;
import com.sun.jdi.CharValue;
import com.sun.jdi.ClassLoaderReference;
import com.sun.jdi.Field;
import com.sun.jdi.IntegerValue;
import com.sun.jdi.LocalVariable;
import com.sun.jdi.Location;
import com.sun.jdi.Method;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.PrimitiveValue;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.StackFrame;
import com.sun.jdi.StringReference;
import com.sun.jdi.ThreadReference;
import com.sun.jdi.VMDisconnectedException;
import com.sun.jdi.Value;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.VoidValue;
import com.sun.jdi.connect.Connector;
import com.sun.jdi.connect.LaunchingConnector;
import com.sun.jdi.event.ClassPrepareEvent;
import com.sun.jdi.event.Event;
import com.sun.jdi.event.EventSet;
import com.sun.jdi.event.ExceptionEvent;
import com.sun.jdi.event.MethodEntryEvent;
import com.sun.jdi.event.MethodExitEvent;
import com.sun.jdi.event.StepEvent;
import com.sun.jdi.event.VMDeathEvent;
import com.sun.jdi.event.VMDisconnectEvent;
import com.sun.jdi.request.ClassPrepareRequest;
import com.sun.jdi.request.EventRequest;
import com.sun.jdi.request.EventRequestManager;
import com.sun.jdi.request.ExceptionRequest;
import com.sun.jdi.request.MethodEntryRequest;
import com.sun.jdi.request.MethodExitRequest;
import com.sun.jdi.request.StepRequest;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Module 2 (second half): one traced run.
 *
 * The user's program runs in its own JVM. This class is its debugger (through the Java Debug Interface):
 * it asks that JVM to stop before every source line, at every method call and return, and at every
 * exception, and at each stop it copies the stack and the reachable heap into a Step.
 */
final class TraceSession {

    private static final String[] JDK_PREFIXES = {"java.", "javax.", "jdk.", "sun.", "com.sun."};
    private static final Set<String> BOXED = Set.of("java.lang.Integer", "java.lang.Long", "java.lang.Double",
            "java.lang.Float", "java.lang.Short", "java.lang.Byte", "java.lang.Character", "java.lang.Boolean");
    private static final Set<String> LISTS = Set.of("java.util.ArrayList");
    private static final Set<String> MAPS = Set.of("java.util.HashMap", "java.util.LinkedHashMap");
    private static final Set<String> SETS = Set.of("java.util.HashSet", "java.util.LinkedHashSet");
    private static final int MAX_FRAMES = 40;
    private static final int MAX_HEAP = 150;
    private static final int MAX_ELEMENTS = 50;
    private static final int MAX_TEXT = 200;
    private static final int MAX_CHANGES = 8;

    record Outcome(List<Step> steps, List<ClassLoad> classLoads, String stdout, String stderr,
                   String limitMessage, String uncaught, int exitCode) {
    }

    private final Path classesDir;
    private final String mainClass;
    private final String stdin;
    private final Limits limits;

    private final List<Step> steps = new ArrayList<>();
    private final List<ClassLoad> classLoads = new ArrayList<>();
    private final List<ReferenceType> userTypes = new ArrayList<>();
    private final Map<Long, Integer> heapIds = new HashMap<>();
    private VirtualMachine vm;
    private ThreadReference thread;
    private StepRequest stepRequest;
    private Capture out;
    private Capture err;
    private String limitMessage;
    private String uncaught;
    private boolean finished;

    TraceSession(Path classesDir, String mainClass, String stdin, Limits limits) {
        this.classesDir = classesDir;
        this.mainClass = mainClass;
        this.stdin = stdin == null ? "" : stdin;
        this.limits = limits;
    }

    Outcome run() throws Exception {
        vm = launch();
        Process process = vm.process();
        out = new Capture(process.getInputStream(), limits.maxOutputChars());
        err = new Capture(process.getErrorStream(), limits.maxOutputChars());
        feedInput(process);
        long deadline = System.currentTimeMillis() + limits.timeoutMs();
        try {
            ClassPrepareRequest prepare = vm.eventRequestManager().createClassPrepareRequest();
            excludeJdk(prepare::addClassExclusionFilter);
            prepare.setSuspendPolicy(EventRequest.SUSPEND_ALL);
            prepare.enable();

            boolean running = true;
            while (running && limitMessage == null && !finished) {
                long wait = deadline - System.currentTimeMillis();
                EventSet events = wait > 0 ? vm.eventQueue().remove(wait) : null;
                if (events == null) {
                    limitMessage = "Stopped: the program ran for more than " + limits.timeoutMs() / 1000
                            + " seconds. Check for a loop that never ends.";
                    break;
                }
                for (Event event : events) {
                    if (event instanceof ClassPrepareEvent e) {
                        onClassPrepare(e);
                    } else if (event instanceof MethodEntryEvent) {
                        onMethodEntry();
                    } else if (event instanceof MethodExitEvent e) {
                        record(StepType.RETURN, e.returnValue(), null);
                    } else if (event instanceof StepEvent) {
                        record(StepType.LINE, null, null);
                    } else if (event instanceof ExceptionEvent e) {
                        onException(e);
                    } else if (event instanceof VMDeathEvent || event instanceof VMDisconnectEvent) {
                        running = false;
                    }
                }
                if (finished) {
                    vm.dispose();       // nothing left to watch: detach so that the JVM can shut down at full speed
                } else if (limitMessage == null) {
                    events.resume();
                }
            }
        } catch (VMDisconnectedException ended) {
            // the program's JVM has gone away, which is the normal end
        } finally {
            if (limitMessage != null) {
                process.destroyForcibly();
            }
        }
        if (!process.waitFor(3, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            process.waitFor(3, TimeUnit.SECONDS);
        }
        String stdout = out.finish();
        String stderr = err.finish();
        int exitCode = process.isAlive() ? -1 : process.exitValue();
        if (limitMessage == null) {
            steps.add(endStep(stdout.length(), stderr.length(), exitCode));
        }
        return new Outcome(steps, classLoads, stdout, stderr, limitMessage, uncaught, exitCode);
    }

    // ---------------------------------------------------------------- starting the program

    private VirtualMachine launch() throws Exception {
        LaunchingConnector connector = Bootstrap.virtualMachineManager().defaultConnector();
        Map<String, Connector.Argument> args = connector.defaultArguments();
        args.get("home").setValue(System.getProperty("java.home"));
        args.get("main").setValue(mainClass);
        args.get("options").setValue("-Xmx128m -Xss512k -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp \""
                + classesDir.toAbsolutePath() + "\"");
        return connector.launch(args);
    }

    private void feedInput(Process process) {
        Thread writer = new Thread(() -> {
            try (OutputStream in = process.getOutputStream()) {
                in.write(stdin.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // the program ended without reading its input
            }
        }, "xray-input");
        writer.setDaemon(true);
        writer.start();
    }

    private interface Filter {
        void add(String pattern);
    }

    private static void excludeJdk(Filter filter) {
        for (String prefix : JDK_PREFIXES) {
            filter.add(prefix + "*");
        }
    }

    private static boolean isUser(ReferenceType type) {
        String name = type.name();
        for (String prefix : JDK_PREFIXES) {
            if (name.startsWith(prefix)) {
                return false;
            }
        }
        return !name.contains("$$Lambda");
    }

    // ---------------------------------------------------------------- events

    private void onClassPrepare(ClassPrepareEvent event) {
        ReferenceType type = event.referenceType();
        if (!isUser(type)) {
            return;
        }
        userTypes.add(type);
        ClassLoaderReference loader = type.classLoader();
        String loaderName = loaderName(loader);
        if (thread == null) {
            // The first class of the program is loaded on the main thread: start watching that thread.
            thread = event.thread();
            EventRequestManager requests = vm.eventRequestManager();
            MethodEntryRequest entry = requests.createMethodEntryRequest();
            excludeJdk(entry::addClassExclusionFilter);
            entry.addThreadFilter(thread);
            entry.enable();
            MethodExitRequest exit = requests.createMethodExitRequest();
            excludeJdk(exit::addClassExclusionFilter);
            exit.addThreadFilter(thread);
            exit.enable();
            ExceptionRequest exceptions = requests.createExceptionRequest(null, true, true);
            exceptions.addThreadFilter(thread);
            exceptions.enable();
            steps.add(new Step(0, StepType.START, mainClass, "", "", -1, -1, List.of(), List.of(), List.of(),
                    "The JVM has started. The " + loaderName + " reads class " + mainClass
                            + " from its .class file and the JVM looks for main(String[] args).",
                    List.of(), 0, 0, null));
        }
        classLoads.add(new ClassLoad(type.name(), loaderName, steps.size() - 1));
    }

    private static String loaderName(ClassLoaderReference loader) {
        if (loader == null) {
            return "bootstrap class loader";
        }
        String type = loader.referenceType().name();
        return type.endsWith("AppClassLoader") ? "application class loader"
                : type.endsWith("PlatformClassLoader") ? "platform class loader" : shortName(type);
    }

    private void onMethodEntry() throws Exception {
        if (stepRequest == null) {
            // Now that we are inside the program's own code, also stop before every new source line.
            stepRequest = vm.eventRequestManager()
                    .createStepRequest(thread, StepRequest.STEP_LINE, StepRequest.STEP_INTO);
            excludeJdk(stepRequest::addClassExclusionFilter);
            stepRequest.enable();
        }
        record(StepType.CALL, null, null);
    }

    private void onException(ExceptionEvent event) throws Exception {
        Location catcher = event.catchLocation();
        boolean thrownByUser = isUser(event.location().declaringType());
        if (catcher != null && !thrownByUser && !isUser(catcher.declaringType())) {
            return;     // thrown and handled inside the Java library
        }
        record(StepType.EXCEPTION, null, event);
    }

    // ---------------------------------------------------------------- taking a snapshot

    private void record(StepType type, Value returned, ExceptionEvent exception) throws Exception {
        List<StackFrame> stack = new ArrayList<>();
        for (StackFrame frame : thread.frames()) {
            if (isUser(frame.location().declaringType())) {
                stack.add(frame);       // newest frame first
            }
        }
        if (stack.isEmpty()) {
            return;
        }
        Location here = stack.get(0).location();
        Method method = here.method();
        String className = here.declaringType().name();
        Step previous = steps.get(steps.size() - 1);
        if (type == StepType.LINE && previous.type() == StepType.CALL && previous.codeIndex() == here.codeIndex()
                && previous.frames().size() == Math.min(stack.size(), MAX_FRAMES + 1)
                && previous.method().equals(method.name()) && previous.className().equals(className)) {
            return;     // the call step already shows this position
        }
        if (steps.size() >= limits.maxSteps()) {
            limitMessage = "Stopped after " + limits.maxSteps()
                    + " steps. This tool is for small programs: try a smaller input or fewer loop rounds.";
            return;
        }
        waitForOutput();

        Deque<ObjectReference> toVisit = new ArrayDeque<>();
        List<Frame> frames = new ArrayList<>();
        for (int i = 0; i < Math.min(stack.size(), MAX_FRAMES); i++) {
            StackFrame frame = stack.get(i);
            Location at = frame.location();
            frames.add(new Frame(at.declaringType().name(), friendly(at.method()), at.lineNumber(),
                    locals(frame, toVisit)));
        }
        if (stack.size() > MAX_FRAMES) {
            frames.add(new Frame("", "... " + (stack.size() - MAX_FRAMES) + " older frames not shown", -1,
                    List.of()));
        }
        Collections.reverse(frames);    // main first, newest last

        List<Var> statics = new ArrayList<>();
        for (ReferenceType t : userTypes) {
            for (Field field : t.fields()) {
                if (field.isStatic() && !field.isSynthetic()) {
                    statics.add(new Var(shortName(t.name()) + "." + field.name(), shortName(field.typeName()),
                            val(t.getValue(field), toVisit)));
                }
            }
        }
        Val result = returned == null || returned instanceof VoidValue ? null : val(returned, toVisit);
        Val thrown = exception == null ? null : val(exception.exception(), toVisit);
        List<HeapObject> heap = heap(toVisit);

        String explanation = switch (type) {
            case CALL -> explainCall(method, frames);
            case RETURN -> explainReturn(method, frames, result, heap);
            case EXCEPTION -> explainException(exception, here);
            default -> explainLine(previous, frames, here);
        };
        steps.add(new Step(steps.size(), type, className, method.name(), method.signature(),
                here.lineNumber(), here.codeIndex(), frames, heap, statics, explanation,
                changes(previous, type, frames, heap, statics), out.length(), err.length(),
                type == StepType.RETURN ? result : thrown));
        if (thrown != null && exception.catchLocation() == null) {
            uncaught = exceptionText(exception.exception());
            finished = true;
        }
        if (type == StepType.RETURN && frames.size() == 1 && method.name().equals("main") && method.isStatic()) {
            finished = true;
        }
    }

    /** Text printed by the line that has just run may still be on its way to us: give it a moment. */
    private void waitForOutput() {
        int seen = out.length() + err.length();
        long quietSince = System.nanoTime();
        long start = quietSince;
        while (System.nanoTime() - quietSince < 300_000 && System.nanoTime() - start < 5_000_000) {
            Thread.onSpinWait();
            int now = out.length() + err.length();
            if (now != seen) {
                seen = now;
                quietSince = System.nanoTime();
            }
        }
    }

    private List<Var> locals(StackFrame frame, Deque<ObjectReference> toVisit) {
        List<Var> vars = new ArrayList<>();
        ObjectReference self = frame.thisObject();
        if (self != null) {
            vars.add(new Var("this", shortName(self.referenceType().name()), val(self, toVisit)));
        }
        try {
            List<LocalVariable> visible = frame.visibleVariables();
            Map<LocalVariable, Value> values = frame.getValues(visible);
            for (LocalVariable variable : visible) {
                vars.add(new Var(variable.name(), shortName(variable.typeName()),
                        val(values.get(variable), toVisit)));
            }
        } catch (AbsentInformationException noDebugInfo) {
            // compiled without -g: nothing to show
        }
        return vars;
    }

    private Val val(Value value, Deque<ObjectReference> toVisit) {
        if (value == null) {
            return new Val("null", null);
        }
        if (value instanceof CharValue c) {
            return new Val("'" + c.value() + "'", null);
        }
        if (value instanceof PrimitiveValue) {
            return new Val(value.toString(), null);
        }
        ObjectReference object = (ObjectReference) value;
        int id = heapIds.computeIfAbsent(object.uniqueID(), key -> heapIds.size() + 1);
        toVisit.add(object);
        String typeName = object.referenceType().name();
        if (object instanceof StringReference s) {
            return new Val(quote(s.value()), id);
        }
        if (BOXED.contains(typeName)) {
            return new Val(val(object.getValue(object.referenceType().fieldByName("value")), toVisit).text(), id);
        }
        return new Val(shortName(typeName), id);
    }

    /** Follows references from the stack and the static fields, so only reachable objects are shown. */
    private List<HeapObject> heap(Deque<ObjectReference> toVisit) {
        Map<Integer, HeapObject> heap = new LinkedHashMap<>();
        while (!toVisit.isEmpty() && heap.size() < MAX_HEAP) {
            ObjectReference object = toVisit.poll();
            int id = heapIds.get(object.uniqueID());
            if (heap.containsKey(id)) {
                continue;
            }
            heap.put(id, null);     // reserve the place so that cycles end
            HeapObject described;
            try {
                described = describe(id, object, toVisit);
            } catch (RuntimeException unreadable) {
                described = new HeapObject(id, shortName(object.referenceType().name()), "other", "", List.of());
            }
            heap.put(id, described);
        }
        List<HeapObject> sorted = new ArrayList<>(heap.values());
        sorted.sort((a, b) -> Integer.compare(a.id(), b.id()));
        return sorted;
    }

    private HeapObject describe(int id, ObjectReference object, Deque<ObjectReference> toVisit) {
        ReferenceType type = object.referenceType();
        String name = type.name();
        String shortType = shortName(name);
        List<Var> fields = new ArrayList<>();
        if (object instanceof StringReference s) {
            return new HeapObject(id, "String", "string", quote(s.value()), fields);
        }
        if (object instanceof ArrayReference array) {
            addElements(fields, array, array.length(), toVisit);
            return new HeapObject(id, shortType, "array", "length " + array.length(), fields);
        }
        if (BOXED.contains(name)) {
            return new HeapObject(id, shortType, "boxed",
                    val(object.getValue(type.fieldByName("value")), toVisit).text(), fields);
        }
        if (LISTS.contains(name)) {
            int size = ((IntegerValue) object.getValue(type.fieldByName("size"))).value();
            addElements(fields, (ArrayReference) object.getValue(type.fieldByName("elementData")), size, toVisit);
            return new HeapObject(id, shortType, "list", "size " + size, fields);
        }
        if (MAPS.contains(name)) {
            for (Value[] entry : entries(object)) {
                fields.add(new Var(val(entry[0], toVisit).text(), "", val(entry[1], toVisit)));
            }
            return new HeapObject(id, shortType, "map", "size " + fields.size(), fields);
        }
        if (SETS.contains(name)) {
            for (Value[] entry : entries((ObjectReference) object.getValue(type.fieldByName("map")))) {
                fields.add(new Var("", "", val(entry[0], toVisit)));
            }
            return new HeapObject(id, shortType, "set", "size " + fields.size(), fields);
        }
        if (name.equals("java.lang.StringBuilder")) {
            return new HeapObject(id, shortType, "other", quote(builderText(object)), fields);
        }
        if (!isUser(type)) {
            return new HeapObject(id, shortType, "other", "", fields);   // a library object: inside not shown
        }
        for (Field field : type.allFields()) {
            if (!field.isStatic() && !field.isSynthetic()) {
                fields.add(new Var(field.name(), shortName(field.typeName()),
                        val(object.getValue(field), toVisit)));
            }
        }
        return new HeapObject(id, shortType, "object", "", fields);
    }

    private void addElements(List<Var> fields, ArrayReference array, int count, Deque<ObjectReference> toVisit) {
        int shown = Math.min(count, MAX_ELEMENTS);
        if (array != null && shown > 0) {
            String elementType = shortName(array.referenceType().name().replaceFirst("\\[\\]$", ""));
            List<Value> values = array.getValues(0, shown);
            for (int i = 0; i < shown; i++) {
                fields.add(new Var(String.valueOf(i), elementType, val(values.get(i), toVisit)));
            }
        }
        if (count > shown) {
            fields.add(new Var("...", "", new Val((count - shown) + " more", null)));
        }
    }

    /** Walks the buckets of a HashMap: each bucket is a chain of nodes holding a key and a value. */
    private static List<Value[]> entries(ObjectReference map) {
        List<Value[]> entries = new ArrayList<>();
        ArrayReference table = (ArrayReference) map.getValue(map.referenceType().fieldByName("table"));
        if (table == null) {
            return entries;
        }
        for (Value bucket : table.getValues()) {
            ObjectReference node = (ObjectReference) bucket;
            while (node != null && entries.size() < MAX_ELEMENTS) {
                ReferenceType nodeType = node.referenceType();
                entries.add(new Value[] {node.getValue(nodeType.fieldByName("key")),
                        node.getValue(nodeType.fieldByName("value"))});
                node = (ObjectReference) node.getValue(nodeType.fieldByName("next"));
            }
        }
        return entries;
    }

    private static String builderText(ObjectReference builder) {
        ReferenceType type = builder.referenceType();
        int count = ((IntegerValue) builder.getValue(type.fieldByName("count"))).value();
        int coder = ((PrimitiveValue) builder.getValue(type.fieldByName("coder"))).intValue();
        ArrayReference bytes = (ArrayReference) builder.getValue(type.fieldByName("value"));
        int length = Math.min(count, MAX_TEXT) << coder;
        byte[] raw = new byte[length];
        List<Value> values = length == 0 ? List.of() : bytes.getValues(0, length);
        for (int i = 0; i < length; i++) {
            raw[i] = ((PrimitiveValue) values.get(i)).byteValue();
        }
        return new String(raw, coder == 0 ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_16LE);
    }

    // ---------------------------------------------------------------- words for the learner

    private static String friendly(Method method) {
        String type = shortName(method.declaringType().name());
        if (method.isConstructor()) {
            return type + " constructor";
        }
        if (method.isStaticInitializer()) {
            return type + " static initialiser";
        }
        return method.name();
    }

    private static String explainCall(Method method, List<Frame> frames) {
        Frame top = frames.get(frames.size() - 1);
        List<String> arguments = new ArrayList<>();
        for (Var v : top.vars()) {
            if (!v.name().equals("this")) {
                arguments.add(v.name() + " = " + v.value().text());
            }
        }
        String with = arguments.isEmpty() ? "" : " with " + String.join(", ", arguments);
        if (method.isStaticInitializer()) {
            return "Class " + shortName(method.declaringType().name())
                    + " is used for the first time, so its static fields are set up.";
        }
        if (method.isConstructor()) {
            return "new " + shortName(method.declaringType().name()) + ": space for the object is reserved on the"
                    + " heap, and its constructor is called" + with + " to fill it in. A new stack frame is pushed.";
        }
        if (frames.size() == 1 && method.name().equals("main")) {
            return "The JVM calls main. A stack frame for main is pushed onto the empty stack.";
        }
        String caller = frames.size() > 1 ? " on top of " + frames.get(frames.size() - 2).method() : "";
        return method.name() + " is called" + with + ". A new stack frame is pushed" + caller + ".";
    }

    private static String explainReturn(Method method, List<Frame> frames, Val result, List<HeapObject> heap) {
        String name = frames.get(frames.size() - 1).method();
        String after = frames.size() == 1 ? " Its stack frame is removed and the stack is empty."
                : " Its stack frame is removed and " + frames.get(frames.size() - 2).method() + " continues.";
        if (result == null) {
            return (method.isConstructor() ? "The " + name + " is finished: the object is ready." : name
                    + " has finished.") + after;
        }
        return name + " returns " + show(result, heap) + "." + after;
    }

    private static String explainLine(Step previous, List<Frame> frames, Location here) {
        String name = frames.get(frames.size() - 1).method();
        if (previous.type() == StepType.RETURN && frames.size() < previous.frames().size()) {
            return "Back in " + name + ". The call is over, and the rest of line " + here.lineNumber() + " runs.";
        }
        return "Line " + here.lineNumber() + " of " + name + " runs next.";
    }

    private static String explainException(ExceptionEvent event, Location here) {
        Location catcher = event.catchLocation();
        String end;
        if (catcher == null) {
            end = " Nothing catches it, so every stack frame is removed and the program stops.";
        } else if (isUser(catcher.declaringType())) {
            end = " The catch block at line " + catcher.lineNumber() + " in " + friendly(catcher.method())
                    + " will handle it.";
        } else {
            end = " Library code will handle it.";
        }
        return exceptionText(event.exception()) + " is thrown at line " + here.lineNumber() + "." + end;
    }

    private static String exceptionText(ObjectReference exception) {
        String text = shortName(exception.referenceType().name());
        Field message = exception.referenceType().fieldByName("detailMessage");
        if (message != null && exception.getValue(message) instanceof StringReference s) {
            text += " (" + s.value() + ")";
        }
        return text;
    }

    private Step endStep(int outLength, int errLength, int exitCode) {
        String explanation = uncaught != null
                ? "The exception was not caught. The JVM printed the error and stopped the program."
                : "The program has ended with exit code " + exitCode
                        + ". The stack is empty, and the JVM gives back all the memory.";
        return new Step(steps.size(), StepType.END, mainClass, "", "", -1, -1, List.of(), List.of(), List.of(),
                explanation, List.of(), outLength, errLength, null);
    }

    // ---------------------------------------------------------------- what changed since the last step

    private static List<String> changes(Step before, StepType type, List<Frame> frames, List<HeapObject> heap,
                                        List<Var> statics) {
        List<String> changes = new ArrayList<>();
        int depth = frames.size();
        if (type != StepType.CALL && depth <= before.frames().size()) {
            Frame now = frames.get(depth - 1);
            Frame then = before.frames().get(depth - 1);
            if (now.method().equals(then.method()) && now.className().equals(then.className())) {
                Map<String, Val> old = byName(then.vars());
                for (Var v : now.vars()) {
                    Val was = old.get(v.name());
                    if (was == null) {
                        changes.add("New variable " + v.name() + " = " + show(v.value(), heap));
                    } else if (!was.equals(v.value())) {
                        changes.add(v.name() + " changed from " + show(was, before.heap()) + " to "
                                + show(v.value(), heap));
                    }
                }
            }
        }
        Map<String, Val> oldStatics = byName(before.statics());
        for (Var v : statics) {
            Val was = oldStatics.get(v.name());
            if (was != null && !was.equals(v.value())) {
                changes.add("Static field " + v.name() + " changed from " + show(was, before.heap()) + " to "
                        + show(v.value(), heap));
            }
        }
        Map<Integer, HeapObject> oldHeap = new HashMap<>();
        before.heap().forEach(o -> oldHeap.put(o.id(), o));
        for (HeapObject object : heap) {
            HeapObject was = oldHeap.remove(object.id());
            String label = object.type() + " #" + object.id();
            if (!structured(object)) {
                continue;
            }
            if (was == null) {
                changes.add("New " + object.type() + " on the heap (#" + object.id() + ")");
            } else if (object.kind().equals("set")) {
                if (object.fields().size() != was.fields().size()) {
                    changes.add(label + " now has " + object.fields().size() + " elements");
                }
            } else {
                Map<String, Val> oldFields = byName(was.fields());
                boolean indexed = object.kind().equals("array") || object.kind().equals("list");
                for (Var f : object.fields()) {
                    String field = indexed ? "[" + f.name() + "]" : f.name();
                    Val old = oldFields.get(f.name());
                    if (old == null) {
                        changes.add(label + ": added " + field + " = " + show(f.value(), heap));
                    } else if (!old.equals(f.value())) {
                        changes.add(label + ": " + field + " changed from " + show(old, before.heap()) + " to "
                                + show(f.value(), heap));
                    }
                }
                if (object.fields().size() < was.fields().size()) {
                    changes.add(label + " now has " + object.fields().size() + " elements");
                }
            }
        }
        for (HeapObject gone : oldHeap.values()) {
            if (structured(gone)) {
                changes.add(gone.type() + " #" + gone.id()
                        + " is no longer referenced, so the garbage collector may remove it");
            }
        }
        if (changes.size() > MAX_CHANGES) {
            int more = changes.size() - MAX_CHANGES;
            changes = new ArrayList<>(changes.subList(0, MAX_CHANGES));
            changes.add("... and " + more + " more changes");
        }
        return changes;
    }

    private static boolean structured(HeapObject object) {
        return !object.kind().equals("string") && !object.kind().equals("boxed") && !object.kind().equals("other");
    }

    private static Map<String, Val> byName(List<Var> vars) {
        Map<String, Val> map = new HashMap<>();
        vars.forEach(v -> map.put(v.name(), v.value()));
        return map;
    }

    /** A value as text: strings and boxed numbers by value, other objects as "Type #id". */
    private static String show(Val value, List<HeapObject> heap) {
        if (value.ref() == null) {
            return value.text();
        }
        for (HeapObject object : heap) {
            if (object.id() == value.ref() && structured(object)) {
                return value.text() + " #" + value.ref();
            }
        }
        return value.text();
    }

    private static String quote(String text) {
        String cut = text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) + "..." : text;
        return "\"" + cut.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    /** java.lang.String[] becomes String[], java.util.ArrayList becomes ArrayList. */
    static String shortName(String typeName) {
        return typeName.replaceAll("(?:[A-Za-z_][A-Za-z0-9_]*\\.)+", "");
    }
}
