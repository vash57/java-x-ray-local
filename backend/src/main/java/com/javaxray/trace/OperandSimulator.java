package com.javaxray.trace;

import com.javaxray.runner.BytecodeService.ClassCode;
import com.javaxray.runner.BytecodeService.Instruction;
import com.javaxray.runner.BytecodeService.LocalSlot;
import com.javaxray.runner.BytecodeService.MethodCode;
import com.javaxray.trace.Trace.Frame;
import com.javaxray.trace.Trace.HeapObject;
import com.javaxray.trace.Trace.Step;
import com.javaxray.trace.Trace.StepType;
import com.javaxray.trace.Trace.Val;
import com.javaxray.trace.Trace.Var;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Works out the operand stack, instruction by instruction.
 *
 * A debugger cannot read the operand stack of a running JVM, so this class replays it. For every step
 * of the trace it starts at the step's bytecode position and executes the instructions itself, up to the
 * position of the next step, pushing and popping exactly as the JVM does. The values of local variables,
 * fields, array elements and returned values come from the recorded snapshots, so the replay shows real
 * values. Where a value cannot be known yet (the result of a library method), it is shown by name and
 * filled in afterwards if the program stores it in a variable.
 *
 * If the replay ever disagrees with what really happened, the step is marked as not complete instead of
 * showing something wrong.
 */
public final class OperandSimulator {

    /** One executed instruction, the operand stack after it (bottom first), and a short explanation. */
    public record Micro(int offset, String text, List<String> stack, String note) {
    }

    /** start is the operand stack when the step begins; complete is false if the replay lost track. */
    public record StepOperands(List<String> start, List<Micro> micro, boolean complete) {
    }

    private static final int MAX_INSTRUCTIONS = 400;
    private static final Pattern MEMBER =
            Pattern.compile("^(?:Interface)?(?:Method|Field) (?:([\\w/$]+)\\.)?\"?(<?[\\w$]+>?)\"?:(\\S+)$");
    private static final Pattern DYNAMIC = Pattern.compile("^InvokeDynamic #\\d+:([\\w$]+):(\\S+)$");
    private static final Pattern SHORT_FORM = Pattern.compile("^([ilfda](?:load|store)|[ilfd]const)_(m?\\d)$");
    private static final Pattern MATH = Pattern.compile("^([ilfd])(add|sub|mul|div|rem|and|or|xor|shl|shr|ushr)$");
    private static final Pattern CONVERT = Pattern.compile("^([ilfd])2([ilfdbcs])$");
    private static final Pattern ARRAY_ACCESS = Pattern.compile("^([bcsilfda])a(load|store)$");
    private static final Pattern BRANCH = Pattern.compile("^if(_icmp|_acmp)?(eq|ne|lt|ge|gt|le|null|nonnull)$");
    private static final Pattern SWITCH_CASE = Pattern.compile("(-?\\d+|default): (\\d+)");
    private static final Map<String, String> SYMBOL = Map.ofEntries(Map.entry("add", "+"), Map.entry("sub", "-"),
            Map.entry("mul", "*"), Map.entry("div", "/"), Map.entry("rem", "%"), Map.entry("and", "&"),
            Map.entry("or", "|"), Map.entry("xor", "^"), Map.entry("shl", "<<"), Map.entry("shr", ">>"),
            Map.entry("ushr", ">>>"), Map.entry("eq", "=="), Map.entry("ne", "!="), Map.entry("lt", "<"),
            Map.entry("ge", ">="), Map.entry("gt", ">"), Map.entry("le", "<="));

    // ------------------------------------------------------------------ small data classes

    /** A value on the operand stack. It is mutable so that an unknown value can be filled in later. */
    private static final class V {
        String text;
        Integer ref;        // heap id, when it is a known object
        Number num;         // the number, when it is a known primitive
        char kind;          // I, J, F, D or A (reference)
        boolean known;
        boolean isNull;

        static V of(char kind, Number num, String text) {
            V v = new V();
            v.kind = kind;
            v.num = num;
            v.text = text;
            v.known = true;
            return v;
        }

        static V number(char kind, Number num) {
            return of(kind, num, String.valueOf(num));
        }

        static V object(String text, Integer ref) {
            V v = of('A', null, text);
            v.ref = ref;
            return v;
        }

        static V nothing() {
            V v = of('A', null, "null");
            v.isNull = true;
            return v;
        }

        static V unknown(char kind, String text) {
            V v = new V();
            v.kind = kind;
            v.text = text;
            return v;
        }

        void become(V other) {
            text = other.text;
            ref = other.ref;
            num = other.num;
            known = other.known;
            isNull = other.isNull;
        }

        boolean wide() {
            return kind == 'J' || kind == 'D';
        }
    }

    private static final class Ins {
        int index;
        int offset;
        int next = -1;      // offset of the following instruction
        boolean lineStart;
        String text;
        String op;
        String arg = "";
        String comment = "";
        String owner;       // class of the field or method, with dots
        String name;
        String desc;

        boolean isInvoke() {
            return op.startsWith("invoke");
        }
    }

    private static final class Code {
        String className;
        MethodCode method;
        Ins[] ins;
        Map<Integer, Integer> indexOf = new HashMap<>();
    }

    private record Draft(int offset, String text, List<V> stack, Supplier<String> note) {
    }

    private static final class DraftStep {
        List<V> start = List.of();
        List<Draft> micro = List.of();
        boolean complete = true;
    }

    /** Everything that changes while instructions run. Copied when both sides of a branch are tried. */
    private static final class State {
        List<V> stack = new ArrayList<>();
        Map<Integer, V> locals = new HashMap<>();
        Map<String, V> written = new HashMap<>();    // fields, statics and array elements changed in this step
        List<Draft> micro = new ArrayList<>();
        Ins stoppedAt;

        State copy() {
            State s = new State();
            s.stack = new ArrayList<>(stack);
            s.locals = new HashMap<>(locals);
            s.written = new HashMap<>(written);
            s.micro = new ArrayList<>(micro);
            return s;
        }

        void push(V v) {
            stack.add(v);
        }

        V pop() {
            if (stack.isEmpty()) {
                throw new IllegalStateException("operand stack underflow");
            }
            return stack.remove(stack.size() - 1);
        }

        void did(Ins x, Supplier<String> note) {
            micro.add(new Draft(x.offset, x.text, List.copyOf(stack), note));
        }
    }

    /** The replay's view of one stack frame of the program. */
    private static final class SimFrame {
        String key;
        Code code;
        State state = new State();
        Ins pending;        // a call that has started and not yet returned
        boolean lost;
        DraftStep last;

        void lose() {
            lost = true;
            pending = null;
            state = new State();
        }
    }

    private interface StopRule {
        boolean stopBefore(Ins x, int executed);
    }

    // ------------------------------------------------------------------ set-up

    private final List<Step> steps;
    private final Map<String, Code> codes = new HashMap<>();
    private final Set<String> userClasses = new HashSet<>();
    private Step now;

    private OperandSimulator(List<Step> steps, List<ClassCode> classes) {
        this.steps = steps;
        for (ClassCode c : classes) {
            userClasses.add(c.name());
            for (MethodCode m : c.methods()) {
                codes.put(c.name() + "." + m.name() + m.descriptor(), parse(c.name(), m));
            }
        }
    }

    public static List<StepOperands> simulate(List<Step> steps, List<ClassCode> classes) {
        List<StepOperands> result = new ArrayList<>();
        DraftStep[] drafts;
        try {
            drafts = new OperandSimulator(steps, classes).run();
        } catch (RuntimeException unexpected) {
            drafts = new DraftStep[steps.size()];
        }
        for (DraftStep d : drafts) {
            if (d == null) {
                result.add(new StepOperands(List.of(), List.of(), false));
                continue;
            }
            List<Micro> micro = new ArrayList<>();
            for (Draft m : d.micro) {
                micro.add(new Micro(m.offset(), m.text(), texts(m.stack()), m.note().get()));
            }
            result.add(new StepOperands(texts(d.start), micro, d.complete));
        }
        return result;
    }

    private static List<String> texts(List<V> stack) {
        return stack.stream().map(v -> v.text).toList();
    }

    private static Code parse(String className, MethodCode method) {
        Code code = new Code();
        code.className = className;
        code.method = method;
        List<Instruction> list = method.instructions();
        code.ins = new Ins[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Instruction in = list.get(i);
            Ins x = new Ins();
            x.index = i;
            x.offset = in.offset();
            x.text = in.text();
            x.lineStart = i == 0 || in.line() != list.get(i - 1).line();
            String body = in.text();
            int comment = body.indexOf(" // ");
            if (comment >= 0) {
                x.comment = body.substring(comment + 4);
                body = body.substring(0, comment);
            }
            int space = body.indexOf(' ');
            x.op = space < 0 ? body : body.substring(0, space);
            x.arg = space < 0 ? "" : body.substring(space + 1).trim();
            Matcher shortForm = SHORT_FORM.matcher(x.op);
            if (shortForm.matches()) {          // iload_1 means iload 1, iconst_m1 means iconst -1
                x.op = shortForm.group(1);
                x.arg = shortForm.group(2).replace("m", "-");
            }
            Matcher member = MEMBER.matcher(x.comment);
            Matcher dynamic = DYNAMIC.matcher(x.comment);
            if (member.matches()) {
                x.owner = member.group(1) == null ? className : member.group(1).replace('/', '.');
                x.name = member.group(2);
                x.desc = member.group(3);
            } else if (dynamic.matches()) {
                x.owner = "";
                x.name = dynamic.group(1);
                x.desc = dynamic.group(2);
            } else if (x.comment.startsWith("class ")) {
                x.owner = x.comment.substring(6).replace('/', '.').replace("\"", "");
            }
            code.ins[i] = x;
            code.indexOf.put(x.offset, i);
            if (i > 0) {
                code.ins[i - 1].next = x.offset;
            }
        }
        return code;
    }

    // ------------------------------------------------------------------ walking through the trace

    private DraftStep[] run() {
        DraftStep[] drafts = new DraftStep[steps.size()];
        for (Step step : steps) {
            for (Frame frame : step.frames()) {
                if (frame.className().isEmpty()) {
                    return drafts;      // very deep recursion: some frames are not recorded
                }
            }
        }
        List<SimFrame> frames = new ArrayList<>();
        for (int s = 0; s < steps.size(); s++) {
            Step step = steps.get(s);
            DraftStep draft = drafts[s] = new DraftStep();
            int depth = step.frames().size();
            if (depth == 0) {
                frames.clear();
                continue;
            }
            if (step.type() == StepType.CALL) {
                while (frames.size() >= depth) {
                    frames.remove(frames.size() - 1);
                }
            }
            while (frames.size() > depth) {
                frames.remove(frames.size() - 1);
            }
            while (frames.size() < depth) {
                SimFrame added = new SimFrame();
                added.lost = !(step.type() == StepType.CALL && frames.size() == depth - 1);
                frames.add(added);
            }
            SimFrame frame = frames.get(depth - 1);
            String key = step.className() + "." + step.method() + step.descriptor();
            if (frame.key == null) {
                frame.key = key;
                frame.code = codes.get(key);
            } else if (!frame.key.equals(key)) {
                frame = new SimFrame();
                frame.key = key;
                frame.code = codes.get(key);
                frame.lost = true;
                frames.set(depth - 1, frame);
            }
            now = step;
            try {
                simulateStep(s, frame, draft);
            } catch (RuntimeException lostTrack) {
                draft.complete = false;
                frame.lose();
            }
            frame.last = draft;
        }
        return drafts;
    }

    private void simulateStep(int s, SimFrame frame, DraftStep draft) {
        Step step = steps.get(s);
        Code code = frame.code;
        if (code == null) {
            throw new IllegalStateException("no bytecode for " + frame.key);
        }
        int position = (int) step.codeIndex();
        Integer at = code.indexOf.get(position);
        if (at == null) {
            throw new IllegalStateException("unknown position " + position);
        }
        int depth = step.frames().size();
        Step previous = steps.get(s - 1);
        State state = frame.state;
        state.written = new HashMap<>();
        state.micro = new ArrayList<>();
        draft.micro = state.micro;

        if (step.type() == StepType.LINE && previous.type() == StepType.EXCEPTION) {
            // a catch block starts with only the exception object on the operand stack
            state.stack.clear();
            state.push(fromVal(previous.result(), 'A', previous.heap()));
            frame.pending = null;
            frame.lost = false;
        }
        if (frame.lost) {
            if (!code.ins[at].lineStart) {
                draft.complete = false;
                return;
            }
            frame.lost = false;     // a statement starts with an empty operand stack
            state.stack.clear();
        }
        seedLocals(frame, step, position);
        draft.start = List.copyOf(state.stack);

        if (frame.pending != null) {
            Ins call = frame.pending;
            frame.pending = null;
            if (call.next != position) {
                throw new IllegalStateException("the call did not come back where expected");
            }
            finishCall(call, previous, depth, state);
        }
        if (step.type() == StepType.RETURN) {
            Ins x = code.ins[at];
            boolean hasValue = !x.op.equals("return");
            V value = hasValue ? state.pop() : null;
            state.did(x, () -> hasValue ? "pops " + value.text + " and hands it to the caller; this frame is removed"
                    : "nothing is returned; this frame is removed");
            return;
        }
        Step next = s + 1 < steps.size() ? steps.get(s + 1) : null;
        if (step.type() == StepType.EXCEPTION || next == null || next.frames().size() < depth) {
            return;
        }

        // the next step that happens in this same frame
        Step later = null;
        boolean afterException = false;
        for (int t = s + 1; t < steps.size(); t++) {
            int size = steps.get(t).frames().size();
            if (size <= depth) {
                if (size == depth && steps.get(t).type() != StepType.CALL) {
                    later = steps.get(t);
                    afterException = later.type() == StepType.LINE && steps.get(t - 1).type() == StepType.EXCEPTION;
                }
                break;
            }
        }
        final Step resume = afterException ? null : later;
        boolean calling = next.frames().size() > depth;
        boolean classInit = calling && next.method().equals("<clinit>");
        StopRule rule;
        Predicate<State> believable = null;
        if (classInit) {
            // the instruction that first uses a class waits while the class is initialised, then runs again
            rule = (x, done) -> resume != null ? x.offset == resume.codeIndex() : uses(x, next.className());
        } else if (calling) {
            rule = (x, done) -> x.isInvoke() && (resume == null ? mayEnter(x, next)
                    : resume.type() == StepType.EXCEPTION ? x.offset == resume.codeIndex()
                    : x.next == resume.codeIndex());
        } else {
            rule = (x, done) -> x.offset == next.codeIndex() && (done > 0 || next.type() != StepType.LINE);
            believable = st -> agrees(code, st, next);
        }
        State end = execute(code, state, at, 0, rule, believable, true);
        if (end == null) {
            throw new IllegalStateException("could not follow the instructions");
        }
        frame.state = end;
        draft.micro = end.micro;
        if (calling && !classInit) {
            Ins call = end.stoppedAt;
            List<V> arguments = popArguments(call, end);
            end.did(call, () -> "calls " + callName(call) + (arguments.isEmpty() ? "" : " with "
                    + String.join(", ", texts(arguments))) + "; the arguments leave this operand stack");
            frame.pending = call;
        }
    }

    /** Gives the replay the real values of the named local variables, and checks it against them. */
    private void seedLocals(SimFrame frame, Step step, int position) {
        Frame top = step.frames().get(step.frames().size() - 1);
        for (LocalSlot slot : frame.code.method.locals()) {
            if (slot.start() > position || position >= slot.start() + slot.length()) {
                continue;
            }
            Var var = top.vars().stream().filter(v -> v.name().equals(slot.name())).findFirst().orElse(null);
            if (var == null) {
                continue;
            }
            V actual = fromVal(var.value(), slot.descriptor().charAt(0), step.heap());
            V simulated = frame.state.locals.get(slot.slot());
            if (simulated != null && (!simulated.known || simulated.kind == 'A' && simulated.ref == null
                    && !simulated.isNull && actual.ref != null)) {
                simulated.become(actual);       // now we know what that value was all along
            } else {
                if (simulated != null && !same(simulated, actual) && frame.last != null) {
                    frame.last.complete = false;
                }
                frame.state.locals.put(slot.slot(), actual);
            }
        }
    }

    private boolean agrees(Code code, State state, Step next) {
        Frame top = next.frames().get(next.frames().size() - 1);
        for (LocalSlot slot : code.method.locals()) {
            if (slot.start() <= next.codeIndex() && next.codeIndex() < slot.start() + slot.length()) {
                V simulated = state.locals.get(slot.slot());
                Var var = top.vars().stream().filter(v -> v.name().equals(slot.name())).findFirst().orElse(null);
                if (simulated != null && var != null
                        && !same(simulated, fromVal(var.value(), slot.descriptor().charAt(0), next.heap()))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean same(V simulated, V actual) {
        if (!simulated.known) {
            return true;
        }
        if (simulated.kind != 'A') {
            return simulated.num != null && simulated.num.equals(actual.num);
        }
        if (simulated.isNull || actual.isNull) {
            return simulated.isNull == actual.isNull;
        }
        return simulated.ref == null || simulated.ref.equals(actual.ref);
    }

    private void finishCall(Ins call, Step previous, int depth, State state) {
        char kind = stackKind(returnType(call.desc));
        if (kind == 'V') {
            state.did(call, () -> callName(call) + " has finished; it returns nothing");
            return;
        }
        boolean returned = previous.type() == StepType.RETURN && previous.frames().size() == depth + 1
                && previous.result() != null && previous.method().equals(call.name)
                && previous.descriptor().equals(call.desc);
        V value = returned ? fromVal(previous.result(), returnType(call.desc).charAt(0), previous.heap())
                : V.unknown(kind, "result of " + call.name + "()");
        state.push(value);
        state.did(call, () -> callName(call) + " returned " + value.text + ", which is pushed");
    }

    private static String callName(Ins call) {
        return call.name.equals("<init>") ? "the " + TraceSession.shortName(call.owner) + " constructor" : call.name;
    }

    private static boolean uses(Ins x, String className) {
        return className.equals(x.owner) && (x.op.equals("new") || x.op.equals("getstatic")
                || x.op.equals("putstatic") || x.op.equals("invokestatic"));
    }

    private boolean mayEnter(Ins x, Step callee) {
        return x.name.equals(callee.method()) || userClasses.contains(x.owner);
    }

    // ------------------------------------------------------------------ executing instructions

    /** Runs instructions until the rule says stop. Returns null if the path cannot be the real one. */
    private State execute(Code code, State state, int at, int executed, StopRule rule, Predicate<State> believable,
                          boolean mayFork) {
        while (true) {
            if (at < 0 || at >= code.ins.length) {
                return null;
            }
            Ins x = code.ins[at];
            if (rule.stopBefore(x, executed)) {
                state.stoppedAt = x;
                return believable == null || believable.test(state) ? state : null;
            }
            if (++executed > MAX_INSTRUCTIONS) {
                return null;
            }
            Matcher branch = BRANCH.matcher(x.op);
            if (branch.matches()) {
                int target = code.indexOf.get(Integer.parseInt(x.arg));
                String how = branch.group(1);
                String test = branch.group(2);
                V right = how != null ? state.pop() : null;
                V left = state.pop();
                Boolean jump = decide(how, test, left, right);
                String asked = how == null ? left.text + (test.contains("null") ? " is " + (test.equals("null") ? ""
                        : "not ") + "null" : " " + SYMBOL.get(test) + " 0")
                        : left.text + " " + SYMBOL.get(test) + " " + right.text;
                if (jump == null) {
                    // the condition depends on a value we do not have: try both ways, keep the one that fits
                    if (!mayFork) {
                        return null;
                    }
                    State yes = state.copy();
                    yes.did(x, () -> asked + " was true, so it jumps to " + x.arg);
                    yes = execute(code, yes, target, executed, rule, believable, false);
                    State no = state.copy();
                    no.did(x, () -> asked + " was false, so it goes on");
                    no = execute(code, no, at + 1, executed, rule, believable, false);
                    return (yes == null) == (no == null) ? null : yes != null ? yes : no;
                }
                state.did(x, () -> asked + " is " + jump + (jump ? ", so it jumps to " + x.arg : ", so it goes on"));
                at = jump ? target : at + 1;
                continue;
            }
            if (x.op.equals("goto") || x.op.equals("goto_w")) {
                state.did(x, () -> "jumps to " + x.arg);
                at = code.indexOf.get(Integer.parseInt(x.arg));
                continue;
            }
            if (x.op.endsWith("switch")) {
                V value = state.pop();
                if (!value.known) {
                    return null;
                }
                String target = null;
                Matcher cases = SWITCH_CASE.matcher(x.arg);
                while (cases.find()) {
                    if (cases.group(1).equals("default") ? target == null
                            : Integer.parseInt(cases.group(1)) == value.num.intValue()) {
                        target = cases.group(2);
                    }
                }
                String chosen = target;
                state.did(x, () -> "the value is " + value.text + ", so it jumps to " + chosen);
                at = code.indexOf.get(Integer.parseInt(target));
                continue;
            }
            step(code, x, state);
            at++;
        }
    }

    private static Boolean decide(String how, String test, V left, V right) {
        if (how == null && test.contains("null")) {
            if (!left.known) {
                return null;
            }
            return left.isNull == test.equals("null");
        }
        if ("_acmp".equals(how)) {
            boolean bothKnown = left.known && right.known && (left.isNull || left.ref != null)
                    && (right.isNull || right.ref != null);
            if (!bothKnown) {
                return null;
            }
            boolean equal = left.isNull ? right.isNull : left.ref.equals(right.ref);
            return equal == test.equals("eq");
        }
        if (left.num == null || right != null && right.num == null) {
            return null;
        }
        int a = left.num.intValue();
        int b = right == null ? 0 : right.num.intValue();
        return switch (test) {
            case "eq" -> a == b;
            case "ne" -> a != b;
            case "lt" -> a < b;
            case "ge" -> a >= b;
            case "gt" -> a > b;
            default -> a <= b;
        };
    }

    /** Executes one instruction that does not jump. */
    private void step(Code code, Ins x, State st) {
        String op = x.op;
        Matcher m;
        if (op.equals("iconst") || op.equals("bipush") || op.equals("sipush")) {
            constant(x, st, V.number('I', Integer.parseInt(x.arg)));
        } else if (op.equals("lconst")) {
            constant(x, st, V.number('J', Long.parseLong(x.arg)));
        } else if (op.equals("fconst")) {
            constant(x, st, V.number('F', Float.parseFloat(x.arg)));
        } else if (op.equals("dconst")) {
            constant(x, st, V.number('D', Double.parseDouble(x.arg)));
        } else if (op.equals("aconst_null")) {
            constant(x, st, V.nothing());
        } else if (op.startsWith("ldc")) {
            constant(x, st, loadConstant(x.comment));
        } else if (op.length() == 5 && op.endsWith("load")) {
            int slot = Integer.parseInt(x.arg);
            V value = st.locals.computeIfAbsent(slot, k -> V.unknown(kindOf(op.charAt(0)), "?"));
            st.push(value);
            String name = slotName(code, slot, x.offset);
            st.did(x, () -> "pushes a copy of " + name + " (" + value.text + ")");
        } else if (op.length() == 6 && op.endsWith("store")) {
            int slot = Integer.parseInt(x.arg);
            V value = st.pop();
            st.locals.put(slot, value);
            String name = slotName(code, slot, x.next);
            st.did(x, () -> "pops " + value.text + " and saves it in " + name);
        } else if (op.equals("iinc")) {
            String[] parts = x.arg.split(",\\s*");
            int slot = Integer.parseInt(parts[0]);
            V old = st.locals.get(slot);
            V value = old != null && old.num != null ? V.number('I', old.num.intValue() + Integer.parseInt(parts[1]))
                    : V.unknown('I', "?");
            st.locals.put(slot, value);
            String name = slotName(code, slot, x.offset);
            st.did(x, () -> "adds " + parts[1] + " to " + name + " directly; it is now " + value.text);
        } else if ((m = MATH.matcher(op)).matches()) {
            char kind = kindOf(op.charAt(0));
            V right = st.pop();
            V left = st.pop();
            V result = left.num != null && right.num != null ? V.number(kind, math(kind, m.group(2), left.num, right.num))
                    : V.unknown(kind, "?");
            st.push(result);
            String symbol = SYMBOL.get(m.group(2));
            st.did(x, () -> left.text + " " + symbol + " " + right.text + " = " + result.text);
        } else if (op.length() == 4 && op.endsWith("neg")) {
            char kind = kindOf(op.charAt(0));
            V value = st.pop();
            V result = value.num != null ? V.number(kind, math(kind, "sub", zero(kind), value.num)) : V.unknown(kind, "?");
            st.push(result);
            st.did(x, () -> "changes the sign: " + result.text);
        } else if ((m = CONVERT.matcher(op)).matches()) {
            V value = st.pop();
            char to = m.group(2).charAt(0);
            V result = value.num != null ? V.number(kindOf(to), convert(to, value.num)) : V.unknown(kindOf(to), "?");
            st.push(result);
            st.did(x, () -> "converts " + value.text + " to " + result.text);
        } else if (op.equals("lcmp") || op.matches("[fd]cmp[lg]")) {
            V right = st.pop();
            V left = st.pop();
            V result = left.num != null && right.num != null ? V.number('I', compare(op, left.num, right.num))
                    : V.unknown('I', "?");
            st.push(result);
            st.did(x, () -> "compares " + left.text + " with " + right.text + ": " + result.text);
        } else if (op.equals("dup")) {
            V top = st.pop();
            st.push(top);
            st.push(top);
            st.did(x, () -> "duplicates the top value");
        } else if (op.equals("dup_x1")) {
            V top = st.pop();
            V below = st.pop();
            st.push(top);
            st.push(below);
            st.push(top);
            st.did(x, () -> "copies the top value and puts the copy two places down");
        } else if (op.equals("dup2")) {
            V top = st.pop();
            if (top.wide()) {
                st.push(top);
                st.push(top);
            } else {
                V below = st.pop();
                st.push(below);
                st.push(top);
                st.push(below);
                st.push(top);
            }
            st.did(x, () -> "duplicates the top " + (top.wide() ? "value" : "two values"));
        } else if (op.equals("pop") || op.equals("pop2")) {
            V top = st.pop();
            if (op.equals("pop2") && !top.wide()) {
                st.pop();
            }
            st.did(x, () -> "throws away " + top.text);
        } else if (op.equals("swap")) {
            V top = st.pop();
            V below = st.pop();
            st.push(top);
            st.push(below);
            st.did(x, () -> "swaps the top two values");
        } else if (op.equals("new")) {
            String type = TraceSession.shortName(x.owner);
            st.push(V.object("new " + type, null));
            st.did(x, () -> "reserves memory for a " + type + " on the heap and pushes a reference to it");
        } else if (op.equals("newarray") || op.equals("anewarray")) {
            V length = st.pop();
            String type = op.equals("newarray") ? x.arg : TraceSession.shortName(x.owner);
            st.push(V.object("new " + type + "[" + length.text + "]", null));
            st.did(x, () -> "creates an array of " + length.text + " " + type + " on the heap and pushes a reference");
        } else if (op.equals("arraylength")) {
            V array = st.pop();
            HeapObject object = heapObject(array);
            V result = object != null && object.text().startsWith("length ")
                    ? V.number('I', Integer.parseInt(object.text().substring(7))) : V.unknown('I', "length");
            st.push(result);
            st.did(x, () -> "pops " + array.text + " and pushes its length (" + result.text + ")");
        } else if ((m = ARRAY_ACCESS.matcher(op)).matches()) {
            arrayAccess(x, st, kindOf(op.charAt(0)), m.group(2).equals("load"));
        } else if (op.equals("getstatic") || op.equals("putstatic") || op.equals("getfield") || op.equals("putfield")) {
            field(x, st);
        } else if (x.isInvoke()) {
            List<V> arguments = popArguments(x, st);
            char kind = stackKind(returnType(x.desc));
            String name = x.name.equals("makeConcatWithConstants") ? "String joining" : callName(x);
            if (kind != 'V') {
                st.push(V.unknown(kind, x.name.equals("makeConcatWithConstants") ? "joined String"
                        : "result of " + x.name + "()"));
            }
            st.did(x, () -> "runs " + name + (arguments.isEmpty() ? "" : " on " + String.join(", ", texts(arguments)))
                    + (kind == 'V' ? "" : " and pushes the result"));
        } else if (op.equals("checkcast") || op.equals("nop")) {
            st.did(x, () -> "");
        } else if (op.equals("instanceof")) {
            st.pop();
            st.push(V.unknown('I', "?"));
            st.did(x, () -> "checks the type and pushes 1 or 0");
        } else {
            throw new IllegalStateException("instruction not supported: " + op);
        }
    }

    private static void constant(Ins x, State st, V value) {
        st.push(value);
        st.did(x, () -> "pushes the constant " + value.text);
    }

    private static V loadConstant(String comment) {
        if (comment.startsWith("String ")) {
            String text = comment.substring(7);
            return V.object("\"" + (text.length() > 60 ? text.substring(0, 60) + "..." : text) + "\"", null);
        }
        String[] parts = comment.split(" ", 2);
        String number = parts.length > 1 ? parts[1] : "";
        return switch (parts[0]) {
            case "int" -> V.number('I', Integer.parseInt(number));
            case "long" -> V.number('J', Long.parseLong(number.replaceAll("[lL]$", "")));
            case "float" -> V.number('F', Float.parseFloat(number.replaceAll("f$", "")));
            case "double" -> V.number('D', Double.parseDouble(number.replaceAll("d$", "")));
            default -> V.object(comment, null);
        };
    }

    private void arrayAccess(Ins x, State st, char kind, boolean load) {
        V value = load ? null : st.pop();
        V index = st.pop();
        V array = st.pop();
        String key = array.ref != null && index.num != null ? "a:" + array.ref + ":" + index.num : null;
        if (!load) {
            if (key != null) {
                st.written.put(key, value);
            }
            st.did(x, () -> "stores " + value.text + " in element [" + index.text + "] of " + array.text);
            return;
        }
        V result = key == null ? null : st.written.get(key);
        HeapObject object = heapObject(array);
        if (result == null && object != null && index.num != null) {
            for (Var element : object.fields()) {
                if (element.name().equals(String.valueOf(index.num))) {
                    result = fromVal(element.value(), typeCode(element.type()), now.heap());
                }
            }
        }
        V pushed = result != null ? result : V.unknown(kind, "element [" + index.text + "]");
        st.push(pushed);
        st.did(x, () -> "reads element [" + index.text + "] of " + array.text + " (" + pushed.text + ")");
    }

    private void field(Ins x, State st) {
        boolean isStatic = x.op.endsWith("static");
        boolean read = x.op.startsWith("get");
        char kind = stackKind(x.desc);
        V value = read ? null : st.pop();
        V object = isStatic ? null : st.pop();
        String label = isStatic ? TraceSession.shortName(x.owner) + "." + x.name : x.name;
        String where = isStatic ? "static field " + label : "field " + label + " of " + object.text;
        String key = isStatic ? "s:" + label : object.ref != null ? "f:" + object.ref + ":" + x.name : null;
        if (!read) {
            if (key != null) {
                st.written.put(key, value);
            }
            st.did(x, () -> "stores " + value.text + " in " + where);
            return;
        }
        V result = key == null ? null : st.written.get(key);
        if (result == null) {
            List<Var> source = isStatic ? now.statics() : heapObject(object) == null ? List.of()
                    : heapObject(object).fields();
            for (Var v : source) {
                if (v.name().equals(label)) {
                    result = fromVal(v.value(), x.desc.charAt(0), now.heap());
                }
            }
        }
        if (result == null) {
            result = kind == 'A' && isStatic ? V.object(label, null) : V.unknown(kind, label);
        }
        V pushed = result;
        st.push(pushed);
        st.did(x, () -> "reads " + where + " (" + pushed.text + ")");
    }

    private static List<V> popArguments(Ins call, State st) {
        int count = argumentCount(call.desc);
        if (!call.op.equals("invokestatic") && !call.op.equals("invokedynamic")) {
            count++;        // the object the method is called on
        }
        List<V> arguments = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            arguments.add(0, st.pop());
        }
        return arguments;
    }

    // ------------------------------------------------------------------ helpers

    private HeapObject heapObject(V value) {
        if (value == null || value.ref == null) {
            return null;
        }
        for (HeapObject object : now.heap()) {
            if (object.id() == value.ref) {
                return object;
            }
        }
        return null;
    }

    private static String slotName(Code code, int slot, int offset) {
        for (LocalSlot local : code.method.locals()) {
            if (local.slot() == slot && local.start() <= offset && offset < local.start() + local.length()) {
                return local.name();
            }
        }
        // a store just before the end of the variable's range, or a hidden compiler variable
        for (LocalSlot local : code.method.locals()) {
            if (local.slot() == slot && offset == local.start() + local.length()) {
                return local.name();
            }
        }
        return "local slot " + slot;
    }

    /** Turns a recorded value into a stack value. code is a descriptor letter: Z C B S I J F D, else an object. */
    private static V fromVal(Val value, char code, List<HeapObject> heap) {
        if (value == null) {
            return V.unknown(stackKind(String.valueOf(code)), "?");
        }
        String text = value.text();
        switch (code) {
            case 'Z':
                return V.of('I', text.equals("true") ? 1 : 0, (text.equals("true") ? "1" : "0") + " (" + text + ")");
            case 'C':
                return V.of('I', (int) text.charAt(1), (int) text.charAt(1) + " (" + text + ")");
            case 'B', 'S', 'I':
                return V.number('I', Integer.parseInt(text));
            case 'J':
                return V.number('J', Long.parseLong(text));
            case 'F':
                return V.number('F', Float.parseFloat(text));
            case 'D':
                return V.number('D', Double.parseDouble(text));
            default:
                if (value.ref() == null) {
                    return V.nothing();
                }
                for (HeapObject object : heap) {
                    if (object.id() == value.ref() && !object.kind().equals("string") && !object.kind().equals("boxed")) {
                        return V.object(text + " #" + value.ref(), value.ref());
                    }
                }
                return V.object(text, value.ref());
        }
    }

    private static char typeCode(String typeName) {
        return switch (typeName) {
            case "boolean" -> 'Z';
            case "char" -> 'C';
            case "byte" -> 'B';
            case "short" -> 'S';
            case "int" -> 'I';
            case "long" -> 'J';
            case "float" -> 'F';
            case "double" -> 'D';
            default -> 'A';
        };
    }

    private static char kindOf(char letter) {
        return switch (letter) {
            case 'l' -> 'J';
            case 'f' -> 'F';
            case 'd' -> 'D';
            case 'a' -> 'A';
            default -> 'I';     // i, b, c, s
        };
    }

    /** The kind of operand stack entry for a descriptor: I, J, F, D, A, or V for void. */
    private static char stackKind(String descriptor) {
        return switch (descriptor.charAt(0)) {
            case 'Z', 'C', 'B', 'S', 'I' -> 'I';
            case 'J' -> 'J';
            case 'F' -> 'F';
            case 'D' -> 'D';
            case 'V' -> 'V';
            default -> 'A';
        };
    }

    private static String returnType(String descriptor) {
        return descriptor.substring(descriptor.indexOf(')') + 1);
    }

    private static int argumentCount(String descriptor) {
        int count = 0;
        int i = 1;
        while (descriptor.charAt(i) != ')') {
            while (descriptor.charAt(i) == '[') {
                i++;
            }
            i = descriptor.charAt(i) == 'L' ? descriptor.indexOf(';', i) + 1 : i + 1;
            count++;
        }
        return count;
    }

    private static Number zero(char kind) {
        if (kind == 'J') {
            return 0L;
        }
        if (kind == 'F') {
            return 0f;
        }
        if (kind == 'D') {
            return 0d;
        }
        return 0;
    }

    private static Number math(char kind, String op, Number a, Number b) {
        switch (kind) {
            case 'J': {
                long x = a.longValue();
                long y = b.longValue();
                return switch (op) {
                    case "add" -> x + y;
                    case "sub" -> x - y;
                    case "mul" -> x * y;
                    case "div" -> x / y;
                    case "rem" -> x % y;
                    case "and" -> x & y;
                    case "or" -> x | y;
                    case "xor" -> x ^ y;
                    case "shl" -> x << y;
                    case "shr" -> x >> y;
                    default -> x >>> y;
                };
            }
            case 'F': {
                float x = a.floatValue();
                float y = b.floatValue();
                return switch (op) {
                    case "add" -> x + y;
                    case "sub" -> x - y;
                    case "mul" -> x * y;
                    case "div" -> x / y;
                    default -> x % y;
                };
            }
            case 'D': {
                double x = a.doubleValue();
                double y = b.doubleValue();
                return switch (op) {
                    case "add" -> x + y;
                    case "sub" -> x - y;
                    case "mul" -> x * y;
                    case "div" -> x / y;
                    default -> x % y;
                };
            }
            default: {
                int x = a.intValue();
                int y = b.intValue();
                return switch (op) {
                    case "add" -> x + y;
                    case "sub" -> x - y;
                    case "mul" -> x * y;
                    case "div" -> x / y;        // dividing by zero throws, and the step is then not followed
                    case "rem" -> x % y;
                    case "and" -> x & y;
                    case "or" -> x | y;
                    case "xor" -> x ^ y;
                    case "shl" -> x << y;
                    case "shr" -> x >> y;
                    default -> x >>> y;
                };
            }
        }
    }

    private static Number convert(char to, Number n) {
        boolean fraction = n instanceof Float || n instanceof Double;
        if (to == 'l') {
            return fraction ? (long) n.doubleValue() : n.longValue();
        }
        if (to == 'f') {
            return n.floatValue();
        }
        if (to == 'd') {
            return n.doubleValue();
        }
        int whole = fraction ? (int) n.doubleValue() : n.intValue();
        if (to == 'b') {
            return (int) (byte) whole;
        }
        if (to == 'c') {
            return (int) (char) whole;
        }
        if (to == 's') {
            return (int) (short) whole;
        }
        return whole;
    }

    private static int compare(String op, Number a, Number b) {
        if (op.equals("lcmp")) {
            return Long.compare(a.longValue(), b.longValue());
        }
        double x = a.doubleValue();
        double y = b.doubleValue();
        if (Double.isNaN(x) || Double.isNaN(y)) {
            return op.endsWith("g") ? 1 : -1;
        }
        return Double.compare(x, y) < 0 ? -1 : x == y ? 0 : 1;
    }
}
