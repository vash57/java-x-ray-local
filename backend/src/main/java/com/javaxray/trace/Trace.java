package com.javaxray.trace;

import com.javaxray.runner.BytecodeService.ClassCode;
import com.javaxray.runner.CompilerService.Problem;
import java.util.List;

/** The JSON sent to the frontend. */
public final class Trace {

    private Trace() {
    }

    public enum Status { OK, COMPILE_ERROR, RUNTIME_ERROR, LIMIT_REACHED }

    public enum StepType { START, LINE, CALL, RETURN, EXCEPTION, END }

    /** ref is the heap id when this is a reference, otherwise null. */
    public record Val(String text, Integer ref) {
    }

    public record Var(String name, String type, Val value) {
    }

    public record Frame(String className, String method, int line, List<Var> vars) {
    }

    /** kind: object, array, string, boxed, list, set, map, or other (a JDK object whose inside is hidden). */
    public record HeapObject(int id, String type, String kind, String text, List<Var> fields) {
    }

    /**
     * State just BEFORE the given line runs. "changes" describes what the previous step did.
     * outLen and errLen say how much of the full console output had been printed by then.
     * result is the returned value of a RETURN step, or the exception object of an EXCEPTION step.
     */
    public record Step(int index, StepType type, String className, String method, String descriptor,
                       int line, long codeIndex, List<Frame> frames, List<HeapObject> heap, List<Var> statics,
                       String explanation, List<String> changes, int outLen, int errLen, Val result) {
    }

    /** A class of the user's program, and the step at which the JVM loaded it. */
    public record ClassLoad(String className, String loader, int step) {
    }

    public record Result(Status status, String message, List<Problem> problems, List<ClassCode> classes,
                         List<Step> steps, List<OperandSimulator.StepOperands> operands,
                         List<ClassLoad> classLoads, String stdout, String stderr, long durationMs) {
    }
}
