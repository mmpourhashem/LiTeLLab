package liTeLLab;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

final class CoreMinimizer {
	@FunctionalInterface
	interface Checker { Z3Runner.Status check(List<Integer> indices) throws IOException; }

	static final class Inconclusive extends IOException {
		private static final long serialVersionUID = 1L;
		Inconclusive() { super("Z3 returned UNKNOWN during core minimization or validation."); }
	}

	static List<Integer> minimize(List<Integer> initial, Checker checker) throws IOException {
		List<Integer> candidate = new ArrayList<>(new TreeSet<>(initial));
		if (candidate.isEmpty()) throw new IOException("Z3 returned an empty core; no LTL core can be certified.");
		require(checker.check(List.copyOf(candidate)), Z3Runner.Status.UNSAT);
		for (int index : new ArrayList<>(candidate)) {
			List<Integer> trial = new ArrayList<>(candidate);
			trial.remove(Integer.valueOf(index));
			Z3Runner.Status status = checker.check(List.copyOf(trial));
			if (status == Z3Runner.Status.UNKNOWN) throw new Inconclusive();
			if (status == Z3Runner.Status.UNSAT) candidate = trial;
		}
		// Explicit certification, independent of Z3's optional minimization heuristic.
		require(checker.check(List.copyOf(candidate)), Z3Runner.Status.UNSAT);
		for (int index : candidate) {
			List<Integer> trial = new ArrayList<>(candidate);
			trial.remove(Integer.valueOf(index));
			require(checker.check(List.copyOf(trial)), Z3Runner.Status.SAT);
		}
		return List.copyOf(candidate);
	}

	private static void require(Z3Runner.Status actual, Z3Runner.Status expected) throws IOException {
		if (actual == Z3Runner.Status.UNKNOWN) throw new Inconclusive();
		if (actual != expected) throw new IOException("Core validation failed: expected " + expected + ", got " + actual + ".");
	}
}
