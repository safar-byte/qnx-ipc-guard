package ipcguard;

import java.util.*;
import java.util.regex.*;

/**
 * Turns one C file into tokens without needing the QNX headers.
 * Comments and preprocessor lines are removed; simple #defines are remembered.
 * For conditional blocks the first branch is analysed ("#if 0" is skipped).
 */
final class SourceFile {
    final String path;
    final String[] lines;
    final List<Token> tokens = new ArrayList<>();
    final Map<String, List<Token>> defines = new HashMap<>();
    private final Map<Integer, Set<String>> ignores = new HashMap<>();

    private static final Pattern IGNORE = Pattern.compile("ipc-guard:\\s*ignore\\s+(IPC\\d+(?:\\s*,\\s*IPC\\d+)*)");
    private static final Pattern DEFINE = Pattern.compile("#\\s*define\\s+(\\w+)(?!\\()\\s+(.+)", Pattern.DOTALL);
    private static final String[] OPS = {"<<=", ">>=", "...", "->", "++", "--", "<<", ">>", "<=", ">=", "==", "!=",
        "&&", "||", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^="};

    SourceFile(String path, String text) {
        this.path = path;
        this.lines = text.split("\r?\n", -1);
        lex(text.replace("\r\n", "\n"));
    }

    String line(int n) { return n >= 1 && n <= lines.length ? lines[n - 1] : ""; }

    /** A suppression comment covers its own line and the line below it. */
    boolean ignored(String rule, int line) {
        return ignores.getOrDefault(line, Set.of()).contains(rule)
            || ignores.getOrDefault(line - 1, Set.of()).contains(rule);
    }

    private void lex(String s) {
        int i = 0, line = 1, n = s.length();
        boolean lineStart = true;
        Deque<boolean[]> conds = new ArrayDeque<>(); // {this branch active, a branch was already taken}
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\n') { line++; i++; lineStart = true; continue; }
            if (Character.isWhitespace(c)) { i++; continue; }
            if (c == '\\' && i + 1 < n && s.charAt(i + 1) == '\n') { i += 2; line++; continue; }
            if (s.startsWith("//", i) || s.startsWith("/*", i)) {
                int end = s.charAt(i + 1) == '/' ? s.indexOf('\n', i) : s.indexOf("*/", i + 2);
                if (end < 0) end = n; else if (s.charAt(i + 1) == '*') end += 2;
                String comment = s.substring(i, end);
                line += count(comment);
                Matcher m = IGNORE.matcher(comment);
                if (m.find()) ignores.computeIfAbsent(line, k -> new HashSet<>()).addAll(List.of(m.group(1).split("\\s*,\\s*")));
                i = end;
                continue;
            }
            if (c == '#' && lineStart) {
                int end = i;
                while (end < n && s.charAt(end) != '\n') {
                    if (s.charAt(end) == '\\' && end + 1 < n && s.charAt(end + 1) == '\n') end++;
                    // A block comment may start on a directive line and run on; leave it for the main loop.
                    if (s.startsWith("/*", end) && s.indexOf("*/", end) > s.indexOf('\n', end)) break;
                    end++;
                }
                end = Math.min(end, n);
                String d = s.substring(i, end);
                directive(d, conds, line);
                line += count(d);
                i = end;
                continue;
            }
            lineStart = false;
            int start = i;
            Token.Kind kind;
            if (c == '"' || c == '\'') {
                i++;
                while (i < n && s.charAt(i) != c && s.charAt(i) != '\n') i += s.charAt(i) == '\\' ? 2 : 1;
                i = Math.min(n, i + 1);
                kind = c == '"' ? Token.Kind.STR : Token.Kind.CHR;
            } else if (Character.isLetter(c) || c == '_') {
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
                kind = Token.Kind.ID;
            } else if (Character.isDigit(c)) {
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
                kind = Token.Kind.NUM;
            } else {
                i++;
                for (String op : OPS) if (s.startsWith(op, start)) { i = start + op.length(); break; }
                kind = Token.Kind.OP;
            }
            if (conds.stream().allMatch(b -> b[0])) tokens.add(new Token(kind, s.substring(start, i), line));
        }
    }

    private void directive(String d, Deque<boolean[]> conds, int line) {
        String t = d.substring(1).strip();
        if (t.startsWith("if")) {
            boolean on = !t.matches("(?s)if\\s+0\\b.*");
            conds.push(new boolean[]{on, on});
        } else if (t.startsWith("el") && !conds.isEmpty()) {
            boolean[] b = conds.peek();
            b[0] = !b[1];
            b[1] = true;
        } else if (t.startsWith("endif") && !conds.isEmpty()) {
            conds.pop();
        } else if (conds.stream().allMatch(b -> b[0])) {
            Matcher m = DEFINE.matcher(d);
            if (m.matches()) defines.put(m.group(1), new SourceFile("", m.group(2).replace("\\\n", " ")).tokens);
        }
    }

    private static int count(String s) { return (int) s.chars().filter(c -> c == '\n').count(); }
}
