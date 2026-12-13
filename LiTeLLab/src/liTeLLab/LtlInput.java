package liTeLLab;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Locates expressions; all actual grammar validation remains in the Xtext parser. */
final class LtlInput {
	static final class FormulaText {
		final int index;
		final int line;
		final String text;

		FormulaText(int index, int line, String text) {
			this.index = index;
			this.line = line;
			this.text = text;
		}

		String name() { return "f" + index; }
	}

	static List<FormulaText> read(String source) {
		String visible = maskComments(source);
		List<FormulaText> result = new ArrayList<>();
		int depth = 0, start = -1, line = 1, startLine = 1;
		boolean quoted = false, escaped = false;
		for (int i = 0; i < visible.length(); i++) {
			char c = visible.charAt(i);
			if (start < 0 && !Character.isWhitespace(c)) {
				if (c != '(')
					throw error(result.size() + 1, line, "Expected a top-level parenthesized LTL formula.");
				start = i;
				startLine = line;
			}
			if (quoted) {
				if (escaped) escaped = false;
				else if (c == '\\') escaped = true;
				else if (c == '"') quoted = false;
			} else if (c == '"') quoted = true;
			else if (c == '(') depth++;
			else if (c == ')') {
				if (--depth == 0) {
					result.add(new FormulaText(result.size() + 1, startLine, source.substring(start, i + 1)));
					start = -1;
				}
			}
			if (c == '\n') line++;
		}
		if (start >= 0)
			throw error(result.size() + 1, startLine, "Unclosed LTL expression.");
		if (result.isEmpty())
			throw new IllegalArgumentException("Input contains no LTL formulas.");
		return List.copyOf(result);
	}

	static IllegalArgumentException error(int index, int line, String message) {
		return new IllegalArgumentException("Formula " + index + " (starting at input line " + line + "): " + message);
	}

	/** Xtext's ^ID escape permits proposition names such as p, next and until. */
	static String forParser(String source) {
		String visible = maskComments(source);
		Pattern atom = Pattern.compile("(\\(\\s*-\\s*[pP]\\s*-\\s*)(\\^?[a-zA-Z_][a-zA-Z_0-9]*)(\\s*\\))");
		Matcher matcher = atom.matcher(visible);
		StringBuffer escaped = new StringBuffer();
		while (matcher.find()) {
			String name = matcher.group(2);
			matcher.appendReplacement(escaped, Matcher.quoteReplacement(matcher.group(1)
					+ (name.startsWith("^") ? name : "^" + name) + matcher.group(3)));
		}
		matcher.appendTail(escaped);
		// The generated lexer reserves 'next' for the counted-next alternative.
		// Spell ordinary X(phi) as its existing, equivalent abbreviation X(phi, 1).
		String normalized = escaped.toString();
		Matcher next = Pattern.compile("\\(\\s*next\\s*(?=\\()").matcher(normalized);
		List<Integer> insertions = new ArrayList<>();
		while (next.find()) {
			int end = next.end(), depth = 0;
			do {
				char c = normalized.charAt(end++);
				if (c == '(') depth++;
				if (c == ')') depth--;
			} while (depth > 0 && end < normalized.length());
			while (end < normalized.length() && Character.isWhitespace(normalized.charAt(end))) end++;
			if (end < normalized.length() && normalized.charAt(end) == ')') insertions.add(end);
		}
		insertions.sort(java.util.Comparator.reverseOrder());
		StringBuilder result = new StringBuilder(normalized);
		for (int position : insertions) result.insert(position, " 1");
		return result.toString();
	}

	/** Preserve offsets and newlines while masking the comments allowed by Terminals. */
	private static String maskComments(String source) {
		char[] chars = source.toCharArray();
		boolean quoted = false, escaped = false;
		int line = 1;
		for (int i = 0; i < chars.length; i++) {
			char c = chars[i];
			if (c == '\n') line++;
			if (quoted) {
				if (escaped) escaped = false;
				else if (c == '\\') escaped = true;
				else if (c == '"') quoted = false;
			} else if (c == '"') quoted = true;
			else if (c == '/' && i + 1 < chars.length && chars[i + 1] == '/') {
				while (i < chars.length && chars[i] != '\n' && chars[i] != '\r') chars[i++] = ' ';
				i--;
			} else if (c == '/' && i + 1 < chars.length && chars[i + 1] == '*') {
				int startLine = line;
				chars[i++] = ' ';
				chars[i++] = ' ';
				while (i + 1 < chars.length && !(chars[i] == '*' && chars[i + 1] == '/')) {
					if (chars[i] == '\n') line++;
					if (chars[i] != '\n' && chars[i] != '\r') chars[i] = ' ';
					i++;
				}
				if (i + 1 >= chars.length)
					throw new IllegalArgumentException("Unclosed block comment at input line " + startLine + ".");
				chars[i++] = ' ';
				chars[i] = ' ';
			}
		}
		return new String(chars);
	}
}
