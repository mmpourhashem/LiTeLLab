package liTeLLab;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Immutable SMT fragments: minimization removes entire formula groups only. */
final class UnsatCoreQuery {
	final List<LtlInput.FormulaText> formulas;
	final Map<String, String> propositionNames;
	private final Map<Integer, String> groups;
	private final String globals;

	UnsatCoreQuery(String source, int bound) {
		if (bound < 1)
			throw new IllegalArgumentException("-uc requires -k >= 1: the existing loop range is 1..k.");
		formulas = LtlInput.read(source);
		Map<String, String> symbols = new LinkedHashMap<>();
		Map<String, String> names = new LinkedHashMap<>();
		Map<Integer, String> assertions = new LinkedHashMap<>();
		Set<String> declarations = new LinkedHashSet<>();
		// Formula objects cannot escape: their names depend on static registries.
		synchronized (Model.class) {
			for (LtlInput.FormulaText input : formulas) {
				try (Model.TranslationState state = new Model.TranslationState("otl_uc_" + input.name() + "_")) {
					Parser parser = new Parser(input.text, name -> {
						String key = name.toUpperCase(Locale.ROOT); // Predicate.equals is case-insensitive.
						String symbol = symbols.get(key);
						if (symbol == null) {
							symbol = "uc_ap_" + (symbols.size() + 1);
							symbols.put(key, symbol);
							names.put(symbol, name);
						}
						return symbol;
					});
					Model model = new Model(parser.getOLtlFormula(), bound, -1);
					String body = model.getFormulaConstraints();
					model.getFormulaDeclarations().lines().filter(line -> !line.isBlank()).sorted().forEach(declarations::add);
					assertions.put(input.index, "(assert (! (and\n" + (body.isBlank() ? "true" : body)
							+ "\n) :named " + input.name() + "))\n");
				} catch (IllegalArgumentException e) {
					throw LtlInput.error(input.index, input.line, e.getMessage());
				}
			}
		}
		groups = Map.copyOf(assertions);
		propositionNames = Map.copyOf(names);
		globals = SMT2Builder.sharedDefinitions(bound) + "\n" + String.join("\n", declarations) + "\n";
	}

	List<Integer> allIndices() {
		List<Integer> result = new ArrayList<>();
		for (LtlInput.FormulaText formula : formulas) result.add(formula.index);
		return result;
	}

	String script(Collection<Integer> indices, boolean minimizeOption) {
		StringBuilder result = new StringBuilder("(set-option :produce-unsat-cores true)\n");
		if (minimizeOption) result.append("(set-option :smt.core.minimize true)\n");
		result.append(globals);
		Set<Integer> selected = new LinkedHashSet<>(indices);
		if (!groups.keySet().containsAll(selected)) throw new IllegalArgumentException("Invalid formula index.");
		for (LtlInput.FormulaText formula : formulas)
			if (selected.contains(formula.index)) result.append(groups.get(formula.index));
		return result.append("(check-sat)\n").toString();
	}

	String renderCore(Collection<Integer> indices) {
		Set<Integer> selected = new LinkedHashSet<>(indices);
		List<String> ordered = new ArrayList<>();
		StringBuilder formulasText = new StringBuilder();
		for (LtlInput.FormulaText formula : formulas) {
			if (selected.contains(formula.index)) {
				ordered.add(Integer.toString(formula.index));
				formulasText.append(formula.index).append(": ").append(formula.text).append('\n');
			}
		}
		return "unsatcores:(" + String.join(", ", ordered) + ")\n" + formulasText;
	}
}
