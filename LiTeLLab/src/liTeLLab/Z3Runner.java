package liTeLLab;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Conditional interactive queries: model/core requests follow the actual status. */
final class Z3Runner {
	enum Status { SAT, UNSAT, UNKNOWN }

	static final class Result {
		final Status status;
		final String payload;
		final String output;
		final String script;

		Result(Status status, String payload, String output, String script) {
			this.status = status;
			this.payload = payload;
			this.output = output;
			this.script = script;
		}
	}

	private final String executable;

	Z3Runner() {
		this(System.getProperty("litellab.z3", System.getenv().getOrDefault("LITELLAB_Z3", "z3")));
	}

	Z3Runner(String executable) { this.executable = executable; }

	boolean supportsCoreMinimization() throws IOException {
		try {
			execute("(set-option :produce-unsat-cores true)\n(set-option :smt.core.minimize true)\n(check-sat)\n", false);
			return true;
		} catch (IOException e) {
			String message = e.getMessage();
			if (message.contains("core.minimize") && (message.contains("unknown parameter")
					|| message.contains("invalid parameter") || message.contains("unknown module"))) return false;
			throw e;
		}
	}

	Result execute(String script, boolean details) throws IOException {
		Process process = new ProcessBuilder(
                    System.getProperty("os.name").contains("Win")
                        && (executable.toLowerCase().endsWith(".bat") || executable.toLowerCase().endsWith(".cmd"))
                            ? List.of("cmd.exe", "/c", "call", executable, "-in", "-smt2", "pp.decimal=true", "pp.single_line=true")
                            : List.of(executable, "-in", "-smt2", "pp.decimal=true", "pp.single_line=true")
                )
				.redirectErrorStream(true).start();
		try (BufferedWriter input = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
				BufferedReader output = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
			input.write(script);
			input.flush();
			String statusLine = nextResponse(output);
			Status status;
			switch (statusLine) {
			case "sat": status = Status.SAT; break;
			case "unsat": status = Status.UNSAT; break;
			case "unknown": status = Status.UNKNOWN; break;
			default: throw new IOException("Unexpected Z3 response: " + statusLine);
			}
			String command = "", payload = "";
			if (details && status != Status.UNKNOWN) {
				command = status == Status.UNSAT ? "(get-unsat-core)\n" : "(get-model)\n";
				input.write(command);
				input.flush();
				payload = readExpression(output);
			}
			input.write("(exit)\n");
			input.flush();
			String line;
			while ((line = output.readLine()) != null)
				if (!line.isBlank() && !line.trim().equals("success"))
					throw new IOException("Unexpected trailing Z3 output: " + line);
			try {
				int exit = process.waitFor();
				if (exit != 0) throw new IOException("Z3 exited with code " + exit);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IOException("Z3 execution interrupted", e);
			}
			return new Result(status, payload, statusLine + "\n" + (payload.isEmpty() ? "" : payload + "\n"), script + command);
		} finally {
			process.destroyForcibly();
		}
	}

	private static String nextResponse(BufferedReader reader) throws IOException {
		String line;
		while ((line = reader.readLine()) != null) {
			line = line.trim();
			if (line.isEmpty() || line.equals("success")) continue;
			if (line.startsWith("(error") || line.startsWith("Error")) throw new IOException("Z3: " + line);
			return line;
		}
		throw new IOException("Z3 ended without a response.");
	}

	private static String readExpression(BufferedReader reader) throws IOException {
		String line = nextResponse(reader);
		StringBuilder expression = new StringBuilder();
		int depth = 0;
		boolean quoted = false, symbol = false;
		do {
			if (expression.length() > 0) expression.append('\n');
			expression.append(line);
			for (int i = 0; i < line.length(); i++) {
				char c = line.charAt(i);
				if (c == '"' && !symbol) {
					if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') i++;
					else quoted = !quoted;
				} else if (c == '|' && !quoted) symbol = !symbol;
				else if (!quoted && !symbol) {
					if (c == '(') depth++;
					if (c == ')') depth--;
				}
			}
			if (depth < 0 || expression.charAt(0) != '(') throw new IOException("Invalid Z3 expression: " + expression);
			if (depth == 0 && !quoted && !symbol) return expression.toString();
			line = reader.readLine();
		} while (line != null);
		throw new IOException("Incomplete Z3 expression.");
	}

	static List<Integer> parseCore(String payload, List<Integer> allowed) throws IOException {
		String text = payload.trim();
		if (!text.startsWith("(") || !text.endsWith(")")) throw new IOException("Invalid Z3 core.");
		String body = text.substring(1, text.length() - 1).trim();
		TreeSet<Integer> indices = new TreeSet<>();
		if (!body.isEmpty()) for (String token : body.split("\\s+")) {
			if (token.startsWith("|") && token.endsWith("|")) token = token.substring(1, token.length() - 1);
			if (!token.matches("f[1-9][0-9]*")) throw new IOException("Invalid Z3 core identifier: " + token);
			int index;
			try { index = Integer.parseInt(token.substring(1)); }
			catch (NumberFormatException e) { throw new IOException("Invalid Z3 core index", e); }
			if (!allowed.contains(index) || !indices.add(index)) throw new IOException("Unexpected Z3 core identifier: " + token);
		}
		return new ArrayList<>(indices);
	}
}
