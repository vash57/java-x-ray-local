package com.javaxray.runner;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

/** Module 2 (first half): runs javap -c and links each instruction to its source line. */
@Service
public class BytecodeService {

    public record Instruction(int offset, String text, int line) {
    }

    /** One row of the LocalVariableTable: slot holds the variable while start <= offset < start + length. */
    public record LocalSlot(int start, int length, int slot, String name, String descriptor) {
    }

    public record MethodCode(String name, String descriptor, String header, List<Instruction> instructions,
                             List<LocalSlot> locals) {
    }

    public record ClassCode(String name, List<MethodCode> methods) {
    }

    private static final Pattern INSTRUCTION = Pattern.compile("^\\s+(\\d+): (\\S.*)$");
    private static final Pattern LINE_ENTRY = Pattern.compile("^\\s+line (\\d+): (\\d+)$");
    private static final Pattern LOCAL_ROW = Pattern.compile("^\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+(\\S+)\\s+(\\S+)$");

    public List<ClassCode> inspect(Path classesDir) throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(classesDir)) {
            files = walk.filter(p -> p.toString().endsWith(".class")).sorted().toList();
        }
        List<ClassCode> classes = new ArrayList<>();
        for (Path file : files) {
            String path = classesDir.relativize(file).toString();
            String name = path.substring(0, path.length() - ".class".length()).replace('\\', '/').replace('/', '.');
            classes.add(new ClassCode(name, parse(name, javap(file))));
        }
        return classes;
    }

    private static String javap(Path classFile) {
        ToolProvider javap = ToolProvider.findFirst("javap")
                .orElseThrow(() -> new IllegalStateException("javap not found. Start the application with a JDK."));
        StringWriter out = new StringWriter();
        PrintWriter writer = new PrintWriter(out);
        // -l adds the line table, -s the descriptors, -p the private members
        int exit = javap.run(writer, writer, "-c", "-l", "-s", "-p", classFile.toString());
        writer.flush();
        if (exit != 0) {
            throw new IllegalStateException("javap failed: " + out);
        }
        return out.toString();
    }

    static List<MethodCode> parse(String className, String output) {
        List<MethodCode> methods = new ArrayList<>();
        String previous = "";
        String header = null;
        String descriptor = null;
        List<String[]> code = new ArrayList<>();
        TreeMap<Integer, Integer> lines = new TreeMap<>();
        StringBuilder switchText = null;
        List<LocalSlot> locals = new ArrayList<>();
        boolean inLocals = false;

        for (String row : output.lines().toList()) {
            if (switchText != null) {          // a switch prints its jump table over several rows
                switchText.append(' ').append(row.trim());
                if (row.trim().equals("}")) {
                    code.get(code.size() - 1)[1] = switchText.toString();
                    switchText = null;
                }
                continue;
            }
            Matcher m;
            if (row.trim().startsWith("descriptor: ")) {
                add(methods, className, header, descriptor, code, lines, locals);
                header = previous.trim();
                descriptor = row.trim().substring("descriptor: ".length());
                code = new ArrayList<>();
                lines = new TreeMap<>();
                locals = new ArrayList<>();
                inLocals = false;
            } else if (row.trim().endsWith("Table:")) {
                inLocals = row.trim().equals("LocalVariableTable:");
            } else if (inLocals && (m = LOCAL_ROW.matcher(row)).matches()) {
                locals.add(new LocalSlot(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                        Integer.parseInt(m.group(3)), m.group(4), m.group(5)));
            } else if ((m = LINE_ENTRY.matcher(row)).matches()) {
                lines.put(Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
            } else if ((m = INSTRUCTION.matcher(row)).matches()) {
                String text = m.group(2).replaceAll("\\s+", " ");
                code.add(new String[] {m.group(1), text});
                if (text.startsWith("tableswitch") || text.startsWith("lookupswitch")) {
                    switchText = new StringBuilder(text);
                }
            }
            previous = row;
        }
        add(methods, className, header, descriptor, code, lines, locals);
        return methods;
    }

    private static void add(List<MethodCode> methods, String className, String header, String descriptor,
                            List<String[]> code, TreeMap<Integer, Integer> lines, List<LocalSlot> locals) {
        if (header == null || code.isEmpty()) {
            return;     // a field, or an abstract method
        }
        String name;
        if (header.equals("static {};")) {
            name = "<clinit>";
        } else {
            String before = header.substring(0, header.indexOf('('));
            name = before.substring(before.lastIndexOf(' ') + 1);
            if (name.equals(className)) {
                name = "<init>";
            }
        }
        List<Instruction> instructions = new ArrayList<>();
        for (String[] c : code) {
            int offset = Integer.parseInt(c[0]);
            var entry = lines.floorEntry(offset);
            instructions.add(new Instruction(offset, c[1], entry == null ? -1 : entry.getValue()));
        }
        methods.add(new MethodCode(name, descriptor, header, instructions, locals));
    }
}
