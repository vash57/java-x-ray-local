package com.javaxray.trace;

import com.javaxray.runner.BytecodeService;
import com.javaxray.runner.BytecodeService.ClassCode;
import com.javaxray.runner.BytecodeService.MethodCode;
import com.javaxray.runner.CompilerService;
import com.javaxray.runner.CompilerService.Problem;
import com.javaxray.runner.Limits;
import com.javaxray.trace.Trace.Result;
import com.javaxray.trace.Trace.Status;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

/** The whole pipeline for one program: compile, read the bytecode, run it under the tracer. */
@Service
public class TraceService {

    private final CompilerService compiler;
    private final BytecodeService bytecode;
    private final Limits limits;

    public TraceService(CompilerService compiler, BytecodeService bytecode, Limits limits) {
        this.compiler = compiler;
        this.bytecode = bytecode;
        this.limits = limits;
    }

    /** One program at a time: this is a single-user tool, and each run starts a second JVM. */
    public synchronized Result trace(String source, String stdin) {
        long started = System.currentTimeMillis();
        Path work = null;
        try {
            work = Files.createTempDirectory("javaxray-");
            Path sources = Files.createDirectory(work.resolve("src"));
            Path classes = Files.createDirectory(work.resolve("classes"));

            List<Problem> problems = compiler.compile(source, sources, classes);
            if (!problems.isEmpty()) {
                return failure("The program did not compile. Fix the marked lines and run it again.", problems,
                        List.of(), started);
            }
            List<ClassCode> code = bytecode.inspect(classes);
            String mainClass = mainClass(code);
            if (mainClass == null) {
                return failure("No main method found. Add: public static void main(String[] args) { ... }",
                        List.of(), code, started);
            }
            TraceSession.Outcome run = new TraceSession(classes, mainClass, stdin, limits).run();
            Status status = run.limitMessage() != null ? Status.LIMIT_REACHED
                    : run.uncaught() != null ? Status.RUNTIME_ERROR : Status.OK;
            String message = run.limitMessage() != null ? run.limitMessage()
                    : run.uncaught() != null ? "The program stopped with an uncaught " + run.uncaught() + "."
                    : "Finished in " + run.steps().size() + " steps with exit code " + run.exitCode() + ".";
            return new Result(status, message, List.of(), code, run.steps(),
                    OperandSimulator.simulate(run.steps(), code), run.classLoads(), run.stdout(), run.stderr(),
                    System.currentTimeMillis() - started);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Tracing was interrupted", e);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Could not run the program: " + e.getMessage(), e);
        } finally {
            delete(work);
        }
    }

    private static Result failure(String message, List<Problem> problems, List<ClassCode> code, long started) {
        return new Result(Status.COMPILE_ERROR, message, problems, code, List.of(), List.of(), List.of(), "", "",
                System.currentTimeMillis() - started);
    }

    private static String mainClass(List<ClassCode> classes) {
        for (ClassCode c : classes) {
            for (MethodCode m : c.methods()) {
                if (m.name().equals("main") && m.descriptor().equals("([Ljava/lang/String;)V")
                        && m.header().contains("static ")) {
                    return c.name();
                }
            }
        }
        return null;
    }

    /** Removes the temporary folder this run created. */
    private static void delete(Path work) {
        if (work == null) {
            return;
        }
        try (Stream<Path> walk = Files.walk(work)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
            // left for the operating system's temp clean-up
        }
    }
}
