# Java X-Ray Local

A step-by-step execution visualiser and complexity analyser for small Core Java programs. It runs entirely on your
own computer.

**Online demo:** <https://vash57.github.io/java-x-ray-local/> replays recordings of the built-in sample programs
(execution, bytecode, quiz and complexity analysis). It has no server behind it, so it cannot run your own code; for
that, run the full version on your own computer as described below.

## Run it

Double-click `run.bat` (or run it in a terminal), wait for `Started JavaXRayApplication`, then open
<http://localhost:8080>.

- `run.bat` starts the app. It builds first if the jar is missing.
- `build.bat` rebuilds everything after you change code. Stop the running app first, because Windows locks the jar.
- `run-mysql.bat` starts the app with MySQL instead of the built-in H2 database (see below).

Needs a JDK (17 or newer) on the PATH. A JRE is not enough, because the app uses `javac`, `javap` and the debugger
interface, which only a JDK contains. Node.js is only needed for building the frontend; a portable copy lives in
`.tools\node`.

## How it works

The page has two views, chosen with the switch in the header: **Execution** (described here) and **Complexity**
(described in the next section). The theme button at the top right switches between light, dark and following the
system.

1. **Code input (React).** You pick a sample or type a program and press *Run and visualise*. The page sends the
   source to `POST /api/trace`.
2. **Compilation (`CompilerService`).** The backend writes the source to a temporary folder and compiles it with the
   JDK's own `javac`, using `-g` so the class files keep variable names and line numbers. Compile errors come back
   with their line number and a beginner-friendly hint.
3. **Bytecode inspection (`BytecodeService`).** `javap -c -l -s -p` is run on every class file. The output is parsed
   into methods and instructions, and each instruction is linked to its source line through the line number table.
4. **Traced execution (`TraceSession`).** The program is started in a *second JVM*, and the backend attaches to it as a
   debugger through the Java Debug Interface (JDI). It asks that JVM to stop:
   - before every new source line (step events),
   - at every method call and return (method entry and exit events, which also give the return value),
   - at every exception,
   - whenever one of the program's classes is loaded.

   At each stop it copies the stack frames with their local variables, follows every reference to collect the reachable
   heap objects, reads the static fields, and notes how much console output has been printed. That copy is one
   **step**. It also compares the step with the one before and writes down what changed in plain English.
5. **Operand stack (`OperandSimulator`).** A debugger cannot read the operand stack of a running JVM, so the backend
   replays it. For each step it executes the bytecode instructions itself, from that step's position to the next
   step's, pushing and popping as the JVM does. Local variables, fields, array elements and returned values are taken
   from the recorded snapshots, so real values are shown. A library method's result is shown by name and filled in
   afterwards if the program stores it in a variable. If the replay ever disagrees with the recorded run, the step
   is marked as not followed instead of showing something wrong.
6. **Replay (React).** The whole list of steps is sent back as JSON. Play, Pause, Next and Previous only move an index
   through that list, so stepping backwards is instant and always correct. The page draws the stack, the heap and an
   SVG arrow for every reference, highlights the current source line and its bytecode instructions, and shows the
   console output as it was at that step. In the Bytecode tab, the operand stack can be stepped one instruction at a
   time with the ◀ ▶ buttons or the up and down arrow keys.
   **Quiz mode** (`quiz.js`) pauses before a step and asks you to predict it: a variable, field or array value, the
   text a line prints, which way a condition goes, or what a method returns. The questions and answers are made from
   the recorded trace. The score is saved with the run and shown in the History tab.
7. **Saving (Spring Data JPA).** Programs you save and a record of every run are stored in the database.

```
Browser (React + Vite)  --REST/JSON-->  Spring Boot  --JDI-->  second JVM running your program
                                          |  javac, javap
                                          +-- H2 or MySQL (saved programs, run history)
```

## Complexity analysis

The **Complexity** view (the switch at the top of the page) estimates how a program's running time and memory grow
with the size of its input. It reads the source only; nothing is run. The page sends the source to
`POST /api/complexity`.

How the estimate is made (`complexity/Analyser`):

1. The JDK's own compiler parses and type-checks the program and hands back its syntax tree. A program that does not
   compile gets its compile errors, not an estimate.
2. **Loops.** For each loop the analyser looks at how the loop variable changes and what it is compared with:
   - a fixed step up or down towards a limit: about n rounds;
   - multiplied or divided each round (`i *= 2`, `n /= 2`), or replaced by a remainder: about log n rounds;
   - `i * i <= n`: about √n rounds;
   - both the start and the limit are numbers written in the code: a fixed number of rounds, O(1);
   - a middle index and a range that is cut in half (binary search): log n; two indexes moving towards each other: n.

   A loop inside a loop multiplies; loops one after another add, and the largest term is kept. A doubling outer loop
   with an inner loop bounded by its variable is recognised as 1 + 2 + 4 + … + n = O(n).
3. **Recursion.** The analyser counts how many times a method calls itself on the longest path (only one branch of an
   `if` can run) and how the argument shrinks (`n - 1`, `n / 2`, a middle index, a remainder, a child node). From those
   it solves the common shapes: linear recursion O(n), halving O(log n), two halves plus linear work O(n log n),
   two or more calls on slightly smaller problems O(2ⁿ), a call inside a loop over the remaining choices O(n!),
   memoised recursion O(n), and partition (quick sort) recursion O(n²) in the worst case.
4. **Calls.** A call to another method of the program carries that method's cost. Common library calls have known
   costs (`Arrays.sort` is O(n log n), `list.contains` is O(n), `HashSet.contains` is O(1)).
5. **Space.** Arrays, collections that are added to inside loops, copies made by library calls, objects stored in a
   loop and the depth of the recursion are *auxiliary* space. Parameters holding data, and a list of values written in
   `main`, are treated as the *input*; total space is the input plus the auxiliary space.

Every finding carries its Big-O, the lines it covers, the pattern that was recognised, an explanation in plain
English, a confidence level and any assumption it needed. Selecting a finding highlights its lines in the code, and
clicking a line selects the finding that covers it. The **Growth chart** tab plots the standard classes from O(1) to
O(n!) for an adjustable input size, with the analysed code's class highlighted.

What it does not do, on purpose:

- It is a pattern recogniser, not a proof. A loop or recursion whose shape it does not recognise (a `while` that runs
  until a queue is empty, a variable changed in two different ways, methods that call each other in a cycle) makes
  the result **"not determined"** rather than a guess. The parts that were recognised are still explained.
- Every input size is called `n`; it does not keep separate sizes such as n and m apart.
- It reports the worst case. Amortised and average-case costs are mentioned only in the notes for known shapes.
- The chart shows theoretical growth with all constant factors taken as 1. It is not a measurement of running time.

## Project layout

| Path | What it is |
| --- | --- |
| `backend/src/main/java/com/javaxray/runner` | Module 1: compiler, bytecode reader, limits |
| `backend/src/main/java/com/javaxray/trace` | Module 2: the JDI tracer and the step model |
| `backend/src/main/java/com/javaxray/complexity` | The time and space complexity analyser |
| `frontend/src` | Module 3: the visualiser (`App`, `CodePanel`, `Memory`, `Bytecode`) and the complexity view (`ComplexityView`, `GrowthChart`) |
| `backend/src/main/java/com/javaxray/library` | Module 4: saved programs, run history, sample programs |
| `backend/src/main/java/com/javaxray/web` | REST API and the localhost-only filter |
| `backend/src/test` | Tests that trace and analyse real programs |

REST API: `GET /api/samples`, `POST /api/trace`, `POST /api/complexity`, `GET|POST /api/programs`, `PUT|DELETE /api/programs/{id}`,
`GET|DELETE /api/history`, `PUT /api/history/{id}/quiz`, `GET /api/info`.

## Database

Two tables hold the data (full definitions and demo queries are in `docs/schema.sql`):

| Table | One row is | Main columns |
| --- | --- | --- |
| `saved_program` | a program you saved | `id`, `title`, `source`, `updated_at` |
| `execution_record` | one run | `id`, `title`, `source`, `status`, `step_count`, `duration_ms`, `output_preview`, `ran_at`, `quiz_right`, `quiz_asked` |

The Java classes `SavedProgram` and `ExecutionRecord` are JPA entities. Hibernate maps them to these tables and
creates the tables on first start; the two `...Repository` interfaces (Spring Data JPA) supply the queries. Full traces
are not stored, because a run can be repeated from its saved source.

- **MySQL:** make sure the MySQL service (`MySQL84`) is running, then run `run-mysql.bat`. It asks only for the password of the MySQL user `root` (typed
  hidden, never written to a file) and uses the database `javaxray` on `localhost:3306`, creating it if needed.
- **H2 (default):** `run.bat` uses an H2 database file in `data\`, so the app also works with no database set up.

The header of the page shows which database is in use. The two databases are separate: programs saved in one do not
appear in the other.

## Limits and safety

- A run stops after 500 steps or 15 seconds, whichever comes first (`xray.*` in `application.properties`).
- The traced program gets at most 128 MB of memory.
- Only the main thread is traced. Large programs are out of scope.
- The app runs whatever Java code it is given, with your own Windows permissions. For that reason the server listens
  on `127.0.0.1` only and refuses requests addressed to any other host name. Do not change it to listen on the network.

## Online demo and licence

The demo on GitHub Pages is a static copy of the page in `docs/`. With the app running, `npm run build:demo` in
`frontend\` records the trace and the complexity report of every sample from the local server
(`scripts/record-demo.mjs`) and builds the page in demo mode, where `demoApi.js` answers from those recordings instead
of calling a server. Saved programs and history last only for the visit. The full app is deliberately not hosted
online: it runs any Java code it is given, which is only safe on your own computer.

The project is open source under the MIT licence (see `LICENSE`).

## Development

Run the backend from your IDE (`JavaXRayApplication`) and the frontend with `npm run dev` in `frontend\`; the page is
then at <http://localhost:5173> with live reload and passes API calls on to port 8080. Run the tests with
`mvnw.cmd test` in `backend\`.
