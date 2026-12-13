The jar file can be executed by the command "java -jar litellab Path_to_the_OLTL_script.txt". This runs the OLTL specification written in the file.

Alternatively, any of three case studies ("exam", "or", and "al") can be executed by giving the case study name instead of file path.

Z3 should be installed on the machine and the file runZ3.sh should be modified according to the Z3 installation.

Litellab will prodcues the following files:
	oltl.output.txt: The main output that can be UNSAT or a trace with the total amount of cost in the end.
	z3.input.smt2: The smt2 script prodcued to be solved by Z3.
	z3.output.smt2: The model prodcued by Z3.

LTL unsatisfiable cores: build from the repository root with ./tools/build.sh.
Run java -jar build/litellab-uc.jar [input.txt] -uc -k 10.
The default input is litellab.input.txt. Each top-level LTL expression receives
one input index; multiline expressions and comments are supported. All formulas
share one trace and loop. UNSAT produces one certified subset-minimal core at
the given bound, SAT produces a trace, and UNKNOWN produces no core.
Set LITELLAB_Z3 to the executable, or put z3 on PATH, for -uc mode.
Normal mode retains the existing runZ3.sh/runZ3.bat configuration.
See ../docs/UNSAT_CORES.md for details and ../tools/test.sh for tests.
