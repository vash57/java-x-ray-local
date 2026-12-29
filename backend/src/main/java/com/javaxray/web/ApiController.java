package com.javaxray.web;

import com.javaxray.complexity.Complexity;
import com.javaxray.complexity.ComplexityService;
import com.javaxray.library.ExecutionRecord;
import com.javaxray.library.ExecutionRecordRepository;
import com.javaxray.library.Samples;
import com.javaxray.library.SavedProgram;
import com.javaxray.library.SavedProgramRepository;
import com.javaxray.runner.Limits;
import com.javaxray.trace.Trace;
import com.javaxray.trace.TraceService;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class ApiController {

    public record TraceRequest(String title, String source, String stdin) {
    }

    public record ProgramRequest(String title, String source) {
    }

    public record QuizScore(int right, int asked) {
    }

    public record ComplexityRequest(String source) {
    }

    private final TraceService tracer;
    private final ComplexityService complexity;
    private final SavedProgramRepository programs;
    private final ExecutionRecordRepository history;
    private final Limits limits;
    private final String database;

    public ApiController(TraceService tracer, ComplexityService complexity, SavedProgramRepository programs, ExecutionRecordRepository history,
                         Limits limits, DataSource dataSource) {
        this.database = describe(dataSource);
        this.tracer = tracer;
        this.complexity = complexity;
        this.programs = programs;
        this.history = history;
        this.limits = limits;
    }

    @GetMapping("/info")
    public Map<String, Object> info() {
        return Map.of("javaVersion", System.getProperty("java.version"),
                "javaVendor", System.getProperty("java.vendor"), "limits", limits, "database", database);
    }

    /** The database in use, for example "MySQL 8.0.40" or "H2 2.4.240". */
    private static String describe(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData meta = connection.getMetaData();
            return meta.getDatabaseProductName() + " " + meta.getDatabaseProductVersion().split("[ -]")[0];
        } catch (SQLException e) {
            return "unknown";
        }
    }

    @GetMapping("/samples")
    public List<Samples.Sample> samples() {
        return Samples.ALL;
    }

    /** Compiles and traces a program, and adds the run to the history. */
    @PostMapping("/trace")
    public ResponseEntity<Trace.Result> trace(@RequestBody TraceRequest request) {
        String source = checkSource(request.source());
        Trace.Result result = tracer.trace(source, request.stdin());
        String output = result.stdout().strip();
        ExecutionRecord run = history.save(new ExecutionRecord(title(request.title()), source, result.status().name(),
                result.steps().size(), result.durationMs(),
                output.length() > 500 ? output.substring(0, 497) + "..." : output));
        // the id lets the page attach a quiz score to this run later
        return ResponseEntity.ok().header("X-Run-Id", String.valueOf(run.getId())).body(result);
    }

    /** Estimates time and space complexity by reading the source. The program is not run. */
    @PostMapping("/complexity")
    public Complexity.Report complexity(@RequestBody ComplexityRequest request) {
        return complexity.analyse(checkSource(request.source()));
    }

    @GetMapping("/programs")
    public List<SavedProgram> programs() {
        return programs.findAllByOrderByUpdatedAtDesc();
    }

    @PostMapping("/programs")
    @ResponseStatus(HttpStatus.CREATED)
    public SavedProgram create(@RequestBody ProgramRequest request) {
        return programs.save(new SavedProgram(title(request.title()), checkSource(request.source())));
    }

    @PutMapping("/programs/{id}")
    public SavedProgram update(@PathVariable long id, @RequestBody ProgramRequest request) {
        SavedProgram program = programs.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No saved program " + id));
        program.update(title(request.title()), checkSource(request.source()));
        return programs.save(program);
    }

    @DeleteMapping("/programs/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        programs.deleteById(id);
    }

    @GetMapping("/history")
    public List<ExecutionRecord> history() {
        return history.findTop50ByOrderByRanAtDesc();
    }

    /** Stores the quiz mode score of one run. */
    @PutMapping("/history/{id}/quiz")
    public ExecutionRecord saveQuizScore(@PathVariable long id, @RequestBody QuizScore score) {
        if (score.right() < 0 || score.right() > score.asked() || score.asked() > 10000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is not a possible quiz score.");
        }
        ExecutionRecord run = history.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No run " + id));
        run.setQuizScore(score.right(), score.asked());
        return history.save(run);
    }

    @DeleteMapping("/history")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearHistory() {
        history.deleteAll();
    }

    private String checkSource(String source) {
        if (source == null || source.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The program is empty.");
        }
        if (source.length() > limits.maxSourceChars()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The program is too long: the limit is "
                    + limits.maxSourceChars() + " characters. This tool is for small programs.");
        }
        return source;
    }

    private static String title(String title) {
        String clean = title == null ? "" : title.strip();
        return clean.isEmpty() ? "Untitled" : clean.length() > 120 ? clean.substring(0, 120) : clean;
    }
}
