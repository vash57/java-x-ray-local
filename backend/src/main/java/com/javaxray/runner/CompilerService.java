package com.javaxray.runner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.springframework.stereotype.Service;

/** Module 1: turns source text into .class files using the JDK's own javac. */
@Service
public class CompilerService {

    public record Problem(long line, long column, String message, String hint) {
    }

    private static final Pattern COMMENTS_AND_STRINGS =
            Pattern.compile("//[^\\n]*|/\\*.*?\\*/|\"(?:\\\\.|[^\"\\\\\\n])*\"", Pattern.DOTALL);
    private static final Pattern PUBLIC_TYPE = Pattern.compile(
            "\\bpublic\\s+(?:(?:final|abstract|sealed|strictfp)\\s+)*(?:class|interface|enum|record)\\s+(\\w+)");

    /** Compiles into outDir and returns the errors; an empty list means success. */
    public List<Problem> compile(String source, Path srcDir, Path outDir) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        if (javac == null) {
            throw new IllegalStateException("No Java compiler found. Start the application with a JDK, not a JRE.");
        }
        Path file = srcDir.resolve(fileName(source));
        Files.writeString(file, source, StandardCharsets.UTF_8);

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm =
                     javac.getStandardFileManager(diagnostics, Locale.ENGLISH, StandardCharsets.UTF_8)) {
            // -g keeps variable names and line numbers, which the tracer needs.
            // -proc:none and our own class path keep the server's libraries out of the user's program.
            List<String> options = List.of("-g", "-proc:none", "-d", outDir.toString(), "-cp", outDir.toString());
            boolean ok = javac.getTask(null, fm, diagnostics, options, null, fm.getJavaFileObjects(file)).call();
            if (ok) {
                return List.of();
            }
        }
        List<Problem> problems = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                problems.add(new Problem(d.getLineNumber(), d.getColumnNumber(),
                        d.getMessage(Locale.ENGLISH), hint(d.getCode())));
            }
        }
        return problems;
    }

    /** javac insists that a public type lives in a file with the same name. */
    public static String fileName(String source) {
        Matcher m = PUBLIC_TYPE.matcher(COMMENTS_AND_STRINGS.matcher(source).replaceAll(" "));
        return (m.find() ? m.group(1) : "Main") + ".java";
    }

    public static String hint(String code) {
        if (code == null) {
            return null;
        }
        if (code.startsWith("compiler.err.expected")) {
            return "Something is missing here. Check for a forgotten semicolon, bracket or name.";
        }
        if (code.startsWith("compiler.err.cant.resolve")) {
            return "Java does not know this name. Check the spelling, or declare or import it first.";
        }
        if (code.startsWith("compiler.err.prob.found.req")) {
            return "The value has a different type from the one needed here.";
        }
        return switch (code) {
            case "compiler.err.var.might.not.have.been.initialized" ->
                    "Give this variable a value before you use it.";
            case "compiler.err.missing.ret.stmt" -> "Every path through this method must return a value.";
            case "compiler.err.premature.eof" -> "The file ended too early. A closing } is probably missing.";
            case "compiler.err.already.defined" -> "This name is already used in the same scope.";
            case "compiler.err.unreported.exception.need.to.catch.or.throw" ->
                    "Use try/catch, or add 'throws' to the method.";
            case "compiler.err.non-static.cant.be.ref" ->
                    "A static method such as main needs an object to use non-static members.";
            default -> null;
        };
    }
}
