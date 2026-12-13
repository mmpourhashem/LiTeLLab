package liTeLLab;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class UnsatCoreMode {
	static void run(String source, int bound) throws IOException {
		Files.deleteIfExists(Path.of("litellab.output.txt"));
		Files.deleteIfExists(Path.of("uc.validation.txt"));
		UnsatCoreQuery query = new UnsatCoreQuery(source, bound);
		Z3Runner solver = new Z3Runner();
		boolean minimize = solver.supportsCoreMinimization();
		String script = query.script(query.allIndices(), minimize);
		Files.writeString(Path.of("z3.input.smt2"), script);
		Z3Runner.Result initial = solver.execute(script, true);
		Files.writeString(Path.of("z3.input.smt2"), initial.script);
		Files.writeString(Path.of("z3.output.txt"), initial.output);
		if (initial.status == Z3Runner.Status.SAT) {
			LiTeLLab.parseOutput(null, "", false, query.propositionNames);
			return;
		}
		if (initial.status == Z3Runner.Status.UNKNOWN) {
			report("UNKNOWN\n");
			return;
		}
		List<Integer> core = Z3Runner.parseCore(initial.payload, query.allIndices());
		StringBuilder validation = new StringBuilder("smt.core.minimize supported: " + minimize + "\n");
		try {
			core = CoreMinimizer.minimize(core, indices -> {
				Z3Runner.Status status = solver.execute(query.script(indices, minimize), false).status;
				validation.append(indices).append(": ").append(status).append('\n');
				return status;
			});
			report(query.renderCore(core));
		} catch (CoreMinimizer.Inconclusive e) {
			report("UNSAT\nMinimal core unavailable: " + e.getMessage() + "\n");
		} finally {
			Files.writeString(Path.of("uc.validation.txt"), validation.toString());
		}
	}

	private static void report(String output) throws IOException {
		Files.writeString(Path.of("litellab.output.txt"), output);
		System.out.print(output);
	}

	static final class Arguments {
		int bound = 10;
		String input = "litellab.input.txt";

		Arguments(String[] args) {
			boolean hasFile = false;
			for (int i = 0; i < args.length; i++) {
				String arg = args[i];
				if (arg.equals("-uc")) continue;
				if (arg.equals("-k") || arg.equals("-m")) {
					if (++i == args.length) throw new IllegalArgumentException("Missing value for " + arg);
					int value;
					try { value = Integer.parseInt(args[i]); }
					catch (NumberFormatException e) { throw new IllegalArgumentException("Invalid integer for " + arg + ": " + args[i]); }
					if (arg.equals("-k")) bound = value;
					// -m is accepted for CLI compatibility; pure LTL has no clock bound.
				} else if (arg.startsWith("-")) throw new IllegalArgumentException("Unknown option: " + arg);
				else {
					if (hasFile) throw new IllegalArgumentException("Only one input file may be supplied.");
					input = arg;
					hasFile = true;
				}
			}
		}
	}
}
