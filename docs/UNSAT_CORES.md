# LTL unsatisfiable cores

Implemented against `UNSAT_cores`, upstream commit `0de281ce2cfde9dbb69cfe5c421b6c835294548d`.

`-uc` computes one **inclusion-minimal unsatisfiable subset at the specified bound**. It does not compute a minimum-cardinality subset, enumerate all cores, or establish unbounded LTL unsatisfiability.

## Build and run

The project uses Java 17, Eclipse/Xtext 2.31.0, EMF, and Guice. The repository has no Maven or Gradle build. The new headless build recompiles all application Java sources against the dependencies already bundled in `litellab.jar`; no runtime dependency is added. The Eclipse language/editor projects and generated grammar are unchanged.

Requirements: JDK 17 or newer, Python 3 for JAR packaging, and Z3. The shell scripts require Bash. With only a Java runtime, the Eclipse compiler can be supplied through `ECJ_JAR` instead of `javac`.

```bash
./tools/build.sh
export LITELLAB_Z3=/absolute/path/to/z3   # optional if z3 is on PATH
java -jar build/litellab-uc.jar -uc -k 10
java -jar build/litellab-uc.jar -k 10 -uc
java -jar build/litellab-uc.jar formulas.txt -k 10 -uc
```

The default input is `litellab.input.txt`. `-k` defaults to 10 and must be at least 1 in core mode, because the existing loop range is `1..k`. The existing `-m` option is accepted in either position; it has no effect for pure LTL. An explicit input filename remains supported. Normal execution without `-uc` still calls `LiTeLLab.run`, `SMT2Builder`, the original `runZ3.sh`/`runZ3.bat`, and the existing renderer. The shorthand `-k 10` now supplies the default filename before entering that same path.

Core mode starts Z3 directly in interactive SMT-LIB mode. Executable selection is `-Dlitellab.z3=...`, then `LITELLAB_Z3`, then `z3` on PATH. This is separate from the legacy launch scripts, whose original machine-specific paths remain untouched. The upstream repository does not pin or distribute a Z3 executable. Core-minimization support is probed on the executable selected for each run.

## Existing architecture and bounded semantics

| Stage | Existing classes and methods | Responsibility |
| --- | --- | --- |
| CLI and input | `LiTeLLab.main`, `run` | Read the explicit input path; scan `-k` and `-m`; invoke the translator. The old `runFromFile` reads `litellab.input.txt` but does not execute it. |
| Grammar and AST | `Parser.parse`, `getTempFormula`, generated Xtext parser | Load one `TempFormula` and convert it to `Predicate`, `And`, `Next`, `Until`, etc. |
| Formula preparation | `Model` constructor, `expandAbbreviations`, `removeAbbreviationsAndRedundantFFromLTLInstances` | Expand counted/interval next, collect and deduplicate subformulas, and prepare optional weighted/clock semantics. |
| Formula constraints | `Model.getLTLSemantics`, `getLoopConstraints`; operator `getSemantics` methods | Define auxiliary vectors, assert the root at state 0, and close the loop for propositions and subformulas. |
| Shared SMT definitions | `SMT2Builder.getFixedPart` | Define the bit-vector temporal operators, one loop index, and its mask. |
| Legacy solver execution | `LiTeLLab.writeSMT2` | Write `z3.input.smt2` and run the platform-specific shell script. |
| Trace output | `LiTeLLab.parseOutput`, `Bitvector.getAtTime`, `ParserIte` | Read `z3.output.txt`, decode bit-vector/model values, mark the loop, and print `litellab.output.txt`. |

A proposition or auxiliary formula is represented by a bit-vector of width `k+2`, covering states `0..k+1`. The root bit at state 0 is true. The single global `i_loop` lies in `1..k`, and `in_loop` is its suffix mask. `loopConF` equates a vector's state `k+1` with its state at `i_loop`.

Propositional classes emit vector equalities. `next` relates positions `0..k` to operand positions `1..k+1`. `yesterday` uses a shift with false at position 0. `since` fixes the initial value and gives the past recurrence. `until` includes its recurrence, last-state conditions, and an eventuality witness on the loop; `release` and the remaining operators reuse these definitions. These equations, including the inherited handling of past operators and loop closure, are reused unchanged.

## Changes and ownership of constraints

| Class/file | Change |
| --- | --- |
| `LiTeLLab` | Dispatch `-uc` before the legacy CLI path; add a trace-renderer overload that maps internal proposition symbols back to input names. |
| `LtlInput` (new) | Locate balanced top-level expressions across lines and comments; preserve original text, index, and starting line. Xtext still validates the grammar. |
| `Parser` | Add opt-in strict diagnostics and a proposition-name mapper. The original constructor and parsing behaviour remain available unchanged. |
| `Model` | Expose the existing declaration/constraint fragments and accept an already parsed formula. `TranslationState` saves, isolates, and restores static registries and configuration. |
| `SMT2Builder` | Extract `sharedDefinitions(k)` for reuse by both modes without changing the generated legacy definitions. |
| `UnsatCoreQuery` (new) | Freeze per-formula encoding strings; declare shared proposition vectors once; construct one named assertion for each original input formula. |
| `Z3Runner` (new) | Probe optional support, execute interactive queries, distinguish SAT/UNSAT/UNKNOWN, and validate returned core names. |
| `CoreMinimizer` (new) | Delete redundant formula groups and certify the final subset. |
| `UnsatCoreMode` (new) | Coordinate input, solving, minimization, logs, trace reuse, and LTL-level output. |
| `tools/build.sh`, `tools/test.sh`, `tools/package_jar.py` (new) | Build the application and run JUnit 5 tests without changing Eclipse dependencies. |

Each formula is translated in an isolated instance of the existing static translation state. Auxiliary names have distinct `otl_uc_fN_` prefixes. All constraints produced for that formula—including every operator equation, state-0 assertion, proposition loop constraint, and auxiliary loop constraint—are frozen into its one named `and` assertion. Declarations remain global.

Predicates are mapped to shared `uc_ap_N` vectors consistently across the entire input, following the case-insensitive identity used by `Predicate.equals`. This also avoids collisions with `f1`, `i_loop`, helper functions, and auxiliary prefixes. Trace output restores the first input spelling. There is exactly one `i_loop` and one `in_loop`; formula isolation does **not** create independent traces.

Only the shared helper definitions and the two formula-independent loop-structure assertions lie outside the named groups. The inherited unused cost declarations are harmless globals. Proposition closure is repeated in each formula that uses that proposition, so deleting a group removes all of its constraints. During minimization, unused declarations remain but impose no restrictions. A defensive `true` body handles a hypothetically empty group.

## Input and compatibility decisions

The input reader understands Xtext-style `//` and `/* ... */` comments, blank lines, multiline formulas, and multiple formulas on one line. Original formula substrings—including internal whitespace and comments—are retained for rendering. Parenthesis errors include an index and input line; Xtext errors include the formula's starting input line plus its relative error line and column. Empty input and malformed formulas fail with an explanatory message and nonzero CLI exit status.

Two issues in the existing generated grammar affect the requested sample:

* `p` is reserved as part of the proposition marker. Before strict parsing, proposition identifiers use Xtext's existing `^ID` escape, allowing the supplied `(-p- p)` spelling without changing its source text.
* The literal `next` used by the counted-next alternative shadows the general unary operator token. Core mode normalizes an ordinary `(next F)` to the existing equivalent `(next F 1)` syntax, including nested uses. Counted/interval forms already present in the input are retained.

These adaptations apply only in `-uc` mode; there is no grammar regeneration or change to the legacy single-formula parsing path. Existing counted-next boundary semantics remain inherited, including the legacy treatment of an explicit count of zero.

This feature accepts **LTL** formulas. Weighted formulas and clock comparisons are explicitly rejected in `-uc` mode rather than assigning misleading cores to optimization or clock constraints. They remain supported through normal mode. A reversed next interval is rejected instead of silently producing an empty expansion.

## Generated example and actual output

The full executable script, original input, raw solver response, final output, and validation log are in [`examples/unsat-core/`](examples/unsat-core/). The recorded run used the rebuilt standalone JAR, `-k 10 -uc`, and Z3 4.13.4 (64 bit).

The generated script begins with:

```smt2
(set-option :produce-unsat-cores true)
(set-option :smt.core.minimize true)
```

After the shared definitions and global declarations, its four formula assertions are:

```smt2
(assert (! (and
  (= otl_uc_f1_0 (bvimpl uc_ap_1 uc_ap_2))
  (= ((_ extract 0 0) otl_uc_f1_0) #b1)
  (loopConF uc_ap_2) (loopConF uc_ap_1) (loopConF otl_uc_f1_0)
) :named f1))
(assert (! (and
  (= ((_ extract 0 0) uc_ap_1) #b1)
  (loopConF uc_ap_1)
) :named f2))
(assert (! (and
  (= otl_uc_f3_0 (bvnot uc_ap_2))
  (= ((_ extract 0 0) otl_uc_f3_0) #b1)
  (loopConF uc_ap_2) (loopConF otl_uc_f3_0)
) :named f3))
(assert (! (and
  (somf otl_uc_f4_0 uc_ap_2)
  (next otl_uc_f4_1 otl_uc_f4_0)
  (= ((_ extract 0 0) otl_uc_f4_1) #b1)
  (loopConF uc_ap_2) (loopConF otl_uc_f4_0) (loopConF otl_uc_f4_1)
) :named f4))
(check-sat)
(get-unsat-core)
```

The excerpt is whitespace-formatted for readability; the adjacent `.smt2` file is the generated script with insignificant trailing whitespace trimmed. In this example `uc_ap_1` is `p` and `uc_ap_2` is `q`.

Actual Z3 response:

```text
unsat
(f3 f2 f1)
```

Actual LiTeLLab output:

```text
unsatcores:(1, 2, 3)
1: (-> (-p- p) (-p- q))
2: (-p- p)
3: (!! (-p- q))
```

Z3 is first sent `check-sat`. Only UNSAT triggers `get-unsat-core`; SAT triggers `get-model` and the existing trace renderer. UNKNOWN produces `UNKNOWN` without either request. The generated script file records the command actually selected. Solver diagnostics, invalid identifiers, truncated responses, and nonzero process exits are errors rather than fabricated results.

## Minimality guarantee

Core minimization does not depend on `smt.core.minimize`. That option is only an optional optimization and is used after a successful runtime probe; an unsupported-option diagnostic disables it.

1. Validate the returned identifiers and check their entire subset is UNSAT.
2. In input order, remove one group and check the remaining subset under the exact same shared constraints and bound.
3. Permanently delete the group only if the remainder is UNSAT.
4. Check the final candidate is UNSAT.
5. For every final member, check that deleting it gives SAT.

A single deletion pass suffices: once removing a member gives SAT, subsequently deleting other assertions cannot make that SAT subset UNSAT. The final explicit certification is retained as a separate check. For an initial core of size `m` and final size `r`, this uses `m+r+2` additional SAT checks, rather than enumerating subsets.

If any required check returns UNKNOWN, the program reports that the full input was UNSAT but a minimal core could not be certified, and emits no `unsatcores:` result. A failed validation or solver error also prevents a core report.

The recorded validation checks are:

```text
[1, 2, 3]: UNSAT
[2, 3]: SAT
[1, 3]: SAT
[1, 2]: SAT
[1, 2, 3]: UNSAT
[2, 3]: SAT
[1, 3]: SAT
[1, 2]: SAT
```

## Automated validation

```bash
LITELLAB_Z3=/absolute/path/to/z3 ./tools/test.sh
```

The script uses the repository's existing JUnit Jupiter framework and Xtext testing support. It downloads pinned test-only JARs if absent; offline locations may be supplied through `JUNIT_CONSOLE_JAR` and `XTEXT_TESTING_JAR`. Reports are written under `build/test-results`.

The original generated parsing test contained `Hello Xtext!`, which fails the repository's LTL grammar on the unmodified branch. Its Xtend source and checked-in generated Java now use `(alwf (-p- a))`; the assertions are unchanged. There were no application-level tests in the CLI project.

Validation completed with Eclipse compiler 3.33.0 targeting Java 17, OpenJDK 21.0.13, and the Z3 4.13.4 executable. All 59 JUnit invocations passed, with zero skipped or failed. See [`test-results.txt`](test-results.txt) for the complete run.

| Required scenario | Result |
| --- | --- |
| Supplied example | Exact `(1, 2, 3)` result, source text retained, formula 4 excluded. |
| SAT set | Model requested; trace rendered with original names, times, and loop. No core request. |
| Singleton core | Independently inconsistent formula reported at its original index 2. |
| Irrelevant formulas | Irrelevant and duplicate formulas removed even when starting from the full set without solver minimization. |
| Minimality | Final UNSAT and every deletion SAT; additional fresh source re-encodings validate the tested cores. UNKNOWN never certifies minimality. |
| Distinct auxiliaries | Formula-specific prefixes, shared propositions, one loop; all formula constraints stay inside their named group. |
| Common-loop semantics | Period-2 and period-3 formulas are separately SAT at `k=3`, jointly UNSAT at `k=3`, jointly SAT at `k=6`. |
| Regression | Fourteen operator/abbreviation comparisons with the legacy conjunction path; normal CLI SAT/UNSAT; byte-identical SMT SHA-256 checks for LTL, weighted, and clock fixtures compiled from the original commit. |
| CLI compatibility | Both `-uc`/`-k` orders; `-m`; default and explicit files; malformed options and missing files. |
| Additional robustness | Multiline/comment input, reserved names, original source output, trivial groups, empty/malformed input, repeated translations, state restoration, actual solver UNKNOWN, mocked optional-option rejection, and invalid solver/core responses. |

A separate smoke test ran the rebuilt standalone JAR on the supplied example and reproduced the saved output. The application still inherits the legacy encoder's single-threaded static-state architecture; core translation scopes isolate sequential runs and restore state on failure, but this change does not make concurrent legacy application runs thread-safe.
