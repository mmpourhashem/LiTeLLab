package liTeLLab;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UnsatCoreTest {
    static final String EXAMPLE = "(-> (-p- p) (-p- q))\n(-p- p)\n(!! (-p- q))\n(next (somf (-p- q)))\n";
    static final String EXPECTED = "unsatcores:(1, 2, 3)\n1: (-> (-p- p) (-p- q))\n2: (-p- p)\n3: (!! (-p- q))\n";
    final Z3Runner solver = new Z3Runner();
    @TempDir Path temporary;

    private Z3Runner.Status status(UnsatCoreQuery query, List<Integer> indices) throws IOException {
        return solver.execute(query.script(indices, false), false).status;
    }

    private List<Integer> core(UnsatCoreQuery query) throws IOException {
        Z3Runner.Result result = solver.execute(query.script(query.allIndices(), false), true);
        assertEquals(Z3Runner.Status.UNSAT, result.status);
        List<Integer> core = CoreMinimizer.minimize(Z3Runner.parseCore(result.payload, query.allIndices()),
                indices -> status(query, indices));
        validateFresh(query, core);
        return core;
    }

    // Re-encode selected source formulas independently of the cached SMT fragments.
    private void validateFresh(UnsatCoreQuery query, List<Integer> core) throws IOException {
        String source = query.formulas.stream().filter(f -> core.contains(f.index)).map(f -> f.text).collect(Collectors.joining("\n"));
        UnsatCoreQuery fresh = new UnsatCoreQuery(source, 10);
        assertEquals(Z3Runner.Status.UNSAT, status(fresh, fresh.allIndices()));
        for (int index : core) {
            String remainder = query.formulas.stream().filter(f -> core.contains(f.index) && f.index != index)
                    .map(f -> f.text).collect(Collectors.joining("\n"));
            if (remainder.isEmpty()) assertEquals(Z3Runner.Status.SAT, status(query, List.of()));
            else {
                UnsatCoreQuery reduced = new UnsatCoreQuery(remainder, 10);
                assertEquals(Z3Runner.Status.SAT, status(reduced, reduced.allIndices()));
            }
        }
    }

    @Test void suppliedExampleAndExactRendering() throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery(EXAMPLE, 10);
        assertEquals(List.of(1, 2, 3), core(query));
        assertEquals(EXPECTED, query.renderCore(List.of(3, 1, 2)));
    }

    @Test void satisfiableSetRequestsOnlyModel() throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery("(-p- p) (next (-p- q)) (alwf (|| (-p- p) (-p- q)))", 10);
        Z3Runner.Result result = solver.execute(query.script(query.allIndices(), false), true);
        assertEquals(Z3Runner.Status.SAT, result.status);
        assertTrue(result.script.endsWith("(get-model)\n"));
        assertFalse(result.script.contains("(get-unsat-core)"));
        assertFalse(result.output.contains("error"));
    }

    @Test void singletonCoreUsesOriginalIndex() throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery("(-p- a) (&& (-p- p) (!! (-p- p))) (somf (-p- r))", 10);
        assertEquals(List.of(2), core(query));
    }

    @Test void irrelevantAndDuplicateFormulasAreRemovedWithoutSolverMinimization() throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery("(-p- x) (-p- p) (somf (-p- y)) (!! (-p- p)) (-p- x)", 10);
        List<Integer> minimal = CoreMinimizer.minimize(query.allIndices(), indices -> status(query, indices));
        assertEquals(List.of(2, 4), minimal);
        validateFresh(query, minimal);
    }

    @Test void multiplePossibleCoresReturnOneCertifiedCore() throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery("(-p- a) (!! (-p- a)) (-p- b) (!! (-p- b))", 10);
        assertEquals(2, core(query).size());
    }

    @Test void temporalAuxiliariesAreLocalAndPropositionsAreShared() throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery("(next (somf (-p- p))) (!! (next (somf (-p- p)))) (alwf (-p- q))", 10);
        assertEquals(List.of(1, 2), core(query));
        String script = query.script(query.allIndices(), false);
        assertEquals(1, occurrences(script, "(declare-const i_loop "));
        assertEquals(1, occurrences(script, "(declare-const uc_ap_1 "));
        List<LtlInput.FormulaText> commands = LtlInput.read(script.replaceAll("(?m);.*$", ""));
        List<String> assertions = commands.stream().map(c -> c.text).filter(c -> c.startsWith("(assert")).collect(Collectors.toList());
        assertEquals(query.formulas.size() + 2, assertions.size()); // only two global structural constraints
        for (int i = 1; i <= 3; i++) {
            final int id = i;
            String group = assertions.stream().filter(c -> c.contains(":named f" + id + ")")).findFirst().orElseThrow();
            assertEquals(1, occurrences(script, ":named f" + i + ")"));
            assertTrue(group.contains("loopConF"));
            assertFalse(group.contains("declare-const"));
            for (int j = 1; j <= 3; j++) if (i != j) assertFalse(group.contains("otl_uc_f" + j + "_"));
        }
        assertEquals(Z3Runner.Status.SAT, status(query, List.of()));
    }

    @Test void incompatiblePeriodsNeedOneCommonLoop() throws Exception {
        String two = "(alwf (<-> (-p- p) (next (!! (-p- p)))))";
        String three = "(&& (-p- q) (next (!! (-p- q))) (next (next (!! (-p- q)))) "
                + "(alwf (<-> (-p- q) (next (next (next (-p- q)))))))";
        UnsatCoreQuery shortTrace = new UnsatCoreQuery(two + "\n" + three, 3);
        assertEquals(Z3Runner.Status.SAT, status(shortTrace, List.of(1)));
        assertEquals(Z3Runner.Status.SAT, status(shortTrace, List.of(2)));
        assertEquals(Z3Runner.Status.UNSAT, status(shortTrace, List.of(1, 2)));
        assertEquals(List.of(1, 2), CoreMinimizer.minimize(List.of(1, 2), ids -> status(shortTrace, ids)));
        UnsatCoreQuery longerTrace = new UnsatCoreQuery(two + "\n" + three, 6);
        assertEquals(Z3Runner.Status.SAT, status(longerTrace, List.of(1, 2)));
    }

    @Test void initialAndLastStateConstraintsAreDisabledTogether() throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery("(yesterday (-p- p)) (somf (-p- q))", 10);
        assertEquals(List.of(1), core(query));
        assertEquals(Z3Runner.Status.SAT, status(query, List.of(2)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"(&& (-p- a))", "(|| (-p- a))", "(&& (-p- a) (-p- a))",
            "(|| (-p- a) (-p- a))", "(next (-p- a) 2 2)"})
    void trivialBooleanAndAbbreviationGroups(String formula) throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery(formula, 10);
        assertEquals(Z3Runner.Status.SAT, status(query, query.allIndices()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"(alwf (-p- a))", "(somf (-p- a))", "(alwp (-p- a))", "(somp (-p- a))",
            "(alw (-p- a))", "(som (-p- a))", "(yesterday (-p- a))", "(next (-p- a) 1)",
            "(next (-p- a) 2 3)", "(until (-p- a) (-p- b))", "(release (-p- a) (-p- b))",
            "(since (-p- a) (-p- b))", "(trigger (-p- a) (-p- b))", "(<-> (-p- a) (-p- b))"})
    void newModeAgreesWithLegacyConjunction(String formula) throws Exception {
        String other = "(!! (-p- a))";
        UnsatCoreQuery query = new UnsatCoreQuery(formula + "\n" + other, 4);
        String legacy;
        try (Model.TranslationState state = new Model.TranslationState("otl")) {
            legacy = new SMT2Builder("(&& " + formula + " " + other + ")", 4, -1).getSMT2Model();
        }
        legacy = legacy.substring(0, legacy.indexOf("(get-model)"));
        assertEquals(solver.execute(legacy, false).status, status(query, query.allIndices()));
    }

    @Test void multilineCommentsAndSeveralExpressionsPerLineKeepOriginalText() throws Exception {
        String first = "(->\n /* ) ( */ (-p- p)\n (-p- q))";
        String source = "// leading (\n\n" + first + " (-p- p) // )\n(!! (-p- q))\n";
        UnsatCoreQuery query = new UnsatCoreQuery(source, 10);
        assertEquals(3, query.formulas.size());
        assertEquals(3, query.formulas.get(0).line);
        assertEquals(first, query.formulas.get(0).text);
        assertTrue(query.renderCore(core(query)).contains("1: " + first));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " \n// comment", "/* comment */", "(-p- a", "(-p- a))", "garbage", "(bogus (-p- a))",
            "(-> (-p- a))", "(next)", "(next (-p- a) 3 2)", "(w (-p- a) 2)", "([>] (-v- c) 1)", "/* open"})
    void invalidInputIsRejected(String input) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> new UnsatCoreQuery(input, 10));
        assertNotNull(error.getMessage());
        assertFalse(error.getMessage().isBlank());
    }

    @Test void malformedSecondFormulaReportsIndexAndLocation() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new UnsatCoreQuery("(-p- a)\n\n(-> (-p- a))", 10));
        assertTrue(error.getMessage().contains("Formula 2"));
        assertTrue(error.getMessage().contains("input line 3"));
    }

    @Test void reservedAndInternalNamesCannotCollide() throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery("(-p- p) (-p- f1) (-p- i_loop) (-p- otl0) (-p- next) (-p- uc_ap_1)", 10);
        assertEquals(6, query.propositionNames.size());
        assertEquals(Z3Runner.Status.SAT, status(query, query.allIndices()));
        assertEquals(List.of(1, 2), core(new UnsatCoreQuery("(-p- a) (!! (-p- A))", 10)));
    }

    @Test void repeatedTranslationsRestoreLegacyStateEvenAfterFailure() {
        ArrayList<OLTLFormula> before = OLTLFormula.ltlInstances;
        String prefix = Model.prefix;
        int bound = Model.getBound();
        UnsatCoreQuery first = new UnsatCoreQuery(EXAMPLE, 10);
        assertThrows(IllegalArgumentException.class, () -> new UnsatCoreQuery("(w (-p- a) 2)", 5));
        new UnsatCoreQuery("(alwf (-p- z))", 3);
        UnsatCoreQuery again = new UnsatCoreQuery(EXAMPLE, 10);
        assertEquals(first.script(first.allIndices(), false), again.script(again.allIndices(), false));
        assertSame(before, OLTLFormula.ltlInstances);
        assertEquals(prefix, Model.prefix);
        assertEquals(bound, Model.getBound());
    }

    @Test void realSolverUnknownNeverRequestsDetails() throws Exception {
        UnsatCoreQuery query = new UnsatCoreQuery(EXAMPLE, 10);
        Z3Runner.Result result = solver.execute("(set-option :rlimit 1)\n" + query.script(query.allIndices(), false), true);
        assertEquals(Z3Runner.Status.UNKNOWN, result.status);
        assertFalse(result.script.contains("get-unsat-core"));
        assertFalse(result.script.contains("get-model"));
    }

    @Test void unknownCannotBeMistakenForMinimality() {
        assertThrows(CoreMinimizer.Inconclusive.class,
                () -> CoreMinimizer.minimize(List.of(1), ids -> Z3Runner.Status.UNKNOWN));
        assertThrows(CoreMinimizer.Inconclusive.class,
                () -> CoreMinimizer.minimize(List.of(1), ids -> ids.isEmpty() ? Z3Runner.Status.UNKNOWN : Z3Runner.Status.UNSAT));
        int[] checks = {0};
        assertThrows(CoreMinimizer.Inconclusive.class, () -> CoreMinimizer.minimize(List.of(1), ids -> {
            if (++checks[0] == 3) return Z3Runner.Status.UNKNOWN;
            return ids.isEmpty() ? Z3Runner.Status.SAT : Z3Runner.Status.UNSAT;
        }));
    }

    @Test void malformedSolverOutputAndCoreAreRejected() throws Exception {
        assertEquals(List.of(1, 2, 3), Z3Runner.parseCore("(f3\n |f1| f2)", List.of(1, 2, 3)));
        for (String text : List.of("sat", "(f0)", "(f9)", "(f1 f1)", "((f1))", "(otl0)"))
            assertThrows(IOException.class, () -> Z3Runner.parseCore(text, List.of(1, 2, 3)));
        assertThrows(IOException.class, () -> solver.execute("(assert undeclared)\n(check-sat)\n", true));
    }

    @Test void realSolverOptionsAreProbedBeforeUse() throws Exception {
        boolean supported = solver.supportsCoreMinimization();
        UnsatCoreQuery query = new UnsatCoreQuery(EXAMPLE, 10);
        Z3Runner.Result result = solver.execute(query.script(query.allIndices(), supported), true);
        assertEquals(supported, result.script.contains("(set-option :smt.core.minimize true)"));
        assertEquals(Z3Runner.Status.UNSAT, result.status);
        assertEquals(List.of(1, 2, 3), Z3Runner.parseCore(result.payload, query.allIndices()));
    }

    @Test void unsupportedMinimizationOptionFallsBack() throws Exception {
        boolean windows = System.getProperty("os.name").contains("Win");
        Path fake = temporary.resolve(windows ? "old-z3.cmd" : "old-z3");
        String fakeScript = windows
                ? "@echo off\r\npowershell.exe -NoProfile -Command \"while (($line = [Console]::ReadLine()) -ne $null) { if ($line -match 'core.minimize') { [Console]::WriteLine('(error unknown parameter core.minimize)'); exit 1 }; if ($line -eq '(exit)') { exit 0 } }\"\r\n"
                : "#!/bin/sh\nwhile IFS= read -r line; do\ncase \"$line\" in\n*core.minimize*) echo '(error \"unknown parameter core.minimize\")'; exit 1;;\nesac\ndone\n";
        Files.writeString(fake, fakeScript);
        if (!windows) assertTrue(fake.toFile().setExecutable(true));
        assertFalse(new Z3Runner(fake.toString()).supportsCoreMinimization());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-uc -k 10", "-k 10 -uc", "-m 2 -uc -k 10", "-uc -k 10 -m 2"})
    void commandLineOrderAndDefaultInput(String options) throws Exception {
        Files.writeString(temporary.resolve("litellab.input.txt"), EXAMPLE);
        assertEquals(0, cli(options.split(" ")));
        assertEquals(EXPECTED, Files.readString(temporary.resolve("litellab.output.txt")));
        assertEquals(EXPECTED, Files.readString(temporary.resolve("console.txt")));
        assertTrue(Files.readString(temporary.resolve("z3.input.smt2")).endsWith("(get-unsat-core)\n"));
        assertTrue(Files.readString(temporary.resolve("uc.validation.txt")).contains("[2, 3]: SAT"));
    }

    @Test void satCliReusesTraceRendererAndRestoresPropositionNames() throws Exception {
        Files.writeString(temporary.resolve("formulas.txt"), "(-p- p) (next (-p- q)) (-p- i_loop) (-p- otl0)");
        assertEquals(0, cli("formulas.txt", "-k", "3", "-uc"));
        String trace = Files.readString(temporary.resolve("litellab.output.txt")).replace("\r\n", "\n");
        assertTrue(trace.contains("--- time 0 ---"));
        assertTrue(trace.contains("--- time 3 ---"));
        assertTrue(trace.contains("*LOOP*"));
        assertTrue(trace.contains("\np\n"));
        assertTrue(trace.contains("\nq\n"));
        assertTrue(trace.contains("\ni_loop\n"));
        assertTrue(trace.contains("\notl0\n"));
        assertFalse(trace.contains("uc_ap_"));
        assertFalse(trace.contains("otl_uc_"));
        assertFalse(trace.contains("unsatcores"));
        assertFalse(Files.readString(temporary.resolve("z3.input.smt2")).contains("get-unsat-core"));
    }

    @Test void unknownCliReportsUnknownWithoutCore() throws Exception {
        boolean windows = System.getProperty("os.name").contains("Win");
        Path fake = temporary.resolve(windows ? "unknown-z3.cmd" : "unknown-z3");
        String fakeScript = windows
                ? "@echo off\r\npowershell.exe -NoProfile -Command \"while (($line = [Console]::ReadLine()) -ne $null) { if ($line -eq '(check-sat)') { [Console]::WriteLine('unknown') }; if ($line -eq '(exit)') { exit 0 } }\"\r\n"
                : "#!/bin/sh\nwhile IFS= read -r line; do\ncase \"$line\" in\n'(check-sat)') echo unknown;;\n'(exit)') exit 0;;\nesac\ndone\n";
        Files.writeString(fake, fakeScript);
        if (!windows) assertTrue(fake.toFile().setExecutable(true));
        Files.writeString(temporary.resolve("litellab.input.txt"), EXAMPLE);
        assertEquals(0, cliWithSolver(fake.toString(), "-uc", "-k", "10"));
        assertEquals("UNKNOWN\n", Files.readString(temporary.resolve("litellab.output.txt")));
    }

    @Test void malformedCliAndMissingFileReturnFailure() throws Exception {
        Files.writeString(temporary.resolve("litellab.input.txt"), "(-p- a)\n(-> (-p- a))");
        assertEquals(1, cli("-uc", "-k", "10"));
        assertTrue(Files.readString(temporary.resolve("console.txt")).contains("Formula 2"));
        assertEquals(1, cli("missing.txt", "-uc"));
        assertEquals(1, cli("-uc", "-k"));
        assertEquals(1, cli("-uc", "-k", "0"));
    }

    @Test void legacyCliStillRunsItsExistingSolverScriptAndTraceRenderer() throws Exception {
                boolean windows = System.getProperty("os.name").contains("Win");
        Path wrapper = temporary.resolve(windows ? "runZ3.bat" : "runZ3.sh");
        String executable = System.getenv().getOrDefault("LITELLAB_Z3", "z3");
        String wrapperText = windows
                ? "@echo off\r\n\"%LITELLAB_Z3%\" z3.input.smt2 pp.decimal=true pp.single_line=true -st > z3.output.txt\r\nexit /b %ERRORLEVEL%\r\n"
                : "#!/bin/sh\nexec '" + executable.replace("'", "'\\''")
                        + "' z3.input.smt2 pp.decimal=true pp.single_line=true > z3.output.txt\n";
        Files.writeString(wrapper, wrapperText);
        if (!windows) assertTrue(wrapper.toFile().setExecutable(true));
        Files.writeString(temporary.resolve("single.txt"), "(alwf (-p- a))");
        assertEquals(0, cli("single.txt", "-k", "3", "-m", "2"));
        String script = Files.readString(temporary.resolve("z3.input.smt2"));
        assertFalse(script.contains(":named"));
        assertFalse(script.contains("produce-unsat-cores"));
        assertTrue(Files.readString(temporary.resolve("litellab.output.txt")).contains("--- time 3 ---"));
        Files.copy(temporary.resolve("single.txt"), temporary.resolve("litellab.input.txt"));
        assertEquals(0, cli("-k", "3"));
        assertEquals(script, Files.readString(temporary.resolve("z3.input.smt2")));
        Files.writeString(temporary.resolve("single.txt"), "(&& (-p- a) (!! (-p- a)))");
        assertEquals(0, cli("single.txt", "-k", "3"));
        assertEquals("UNSAT\n", Files.readString(temporary.resolve("litellab.output.txt")).replace("\r\n", "\n"));
    }

    @Test void legacySmtIsByteIdenticalToUnmodifiedBranch() throws Exception {
        // SHA-256 values captured from source compiled at upstream commit 0de281c.
        String[][] cases = {
            {"(&& (alwf (-> (-p- a) (somf (-p- b)))) (next (-p- a) 1))", "bf26d6f47c459ce6530c84537bfa85a4e7ff3c6508e7edc8858ea6941e978ba4"},
            {"(&& (w (-p- a) 2) (next (w (-p- b) 3) 1))", "8c31a253f9bc0a70006b94bab00fd7e72531609aa57ca9560f46513de1404708"},
            {"(&& ([=] (-v- c) 0) (somf ([>] (-v- c) 1)))", "ed76df62c2d5e6a6810d24e652f2c7a53809df65f56c68f21643fdabb1ada8c3"}
        };
        for (String[] entry : cases) {
            try (Model.TranslationState state = new Model.TranslationState("otl")) {
                String smt = new SMT2Builder(entry[0], 4, -1).getSMT2Model();
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(smt.getBytes(StandardCharsets.UTF_8)));
                assertEquals(entry[1], hash);
            }
        }
    }

    private int cli(String... args) throws Exception {
        return cliWithSolver(System.getenv().getOrDefault("LITELLAB_Z3", "z3"), args);
    }

    private int cliWithSolver(String executable, String... args) throws Exception {
        String testClasspath = System.getProperty("litellab.test.classpath",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", testClasspath, "liTeLLab.LiTeLLab"));
        command.addAll(Arrays.asList(args));
        ProcessBuilder builder = new ProcessBuilder(command).directory(temporary.toFile()).redirectErrorStream(true)
                .redirectOutput(temporary.resolve("console.txt").toFile());
        builder.environment().put("LITELLAB_Z3", executable);
        builder.environment().put("PATH", temporary + java.io.File.pathSeparator + builder.environment().getOrDefault("PATH", ""));
        Process process = builder.start();
        if (!process.waitFor(45, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            fail("CLI timed out");
        }
        return process.exitValue();
    }

    private static int occurrences(String text, String needle) {
        return (text.length() - text.replace(needle, "").length()) / needle.length();
    }
}
