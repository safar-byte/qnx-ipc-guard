package ipcguard;

import java.util.*;

/**
 * A tolerant parser for function bodies. It never needs type information, so it
 * works on any machine, with or without the QNX SDP installed.
 */
final class Parser {
    private final SourceFile file;
    private final List<Token> t;
    private int p;

    Parser(SourceFile file) { this.file = file; this.t = file.tokens; }

    List<Function> functions() {
        List<Function> out = new ArrayList<>();
        int i = 0;
        while (i < t.size()) {
            Token k = t.get(i);
            if (k.is("(")) {
                int close = match(t, i);
                if (i > 0 && t.get(i - 1).isId() && close + 1 < t.size() && t.get(close + 1).is("{")) {
                    int end = match(t, close + 1);
                    p = close + 1;
                    Stmt body = statement();
                    out.add(new Function(file, t.get(i - 1).text(), params(i + 1, close), body,
                        t.subList(i, Math.min(end + 1, t.size())), t.get(i - 1).line(), t.get(Math.min(end, t.size() - 1)).line()));
                    i = end + 1;
                } else i = close + 1;
            } else if (k.is("{")) {
                boolean externC = i > 0 && t.get(i - 1).kind() == Token.Kind.STR;
                i = externC ? i + 1 : match(t, i) + 1;
            } else i++;
        }
        return out;
    }

    private List<String> params(int from, int to) {
        List<String> out = new ArrayList<>();
        for (List<Token> a : split(t.subList(from, to), ",")) {
            String name = "";
            for (Token k : a) { if (k.is("[")) break; if (k.isId()) name = k.text(); }
            out.add(name);
        }
        return out;
    }

    private boolean at(String s) { return p < t.size() && t.get(p).is(s); }

    private List<Token> parens() {
        if (!at("(")) return List.of();
        int close = match(t, p);
        List<Token> r = t.subList(p + 1, Math.min(close, t.size()));
        p = close + 1;
        return r;
    }

    /** Reads up to the given terminator at nesting depth zero and steps over it. */
    private List<Token> until(String stop) {
        int from = p;
        while (p < t.size() && !at(stop) && !at("}")) p = opens(t.get(p)) ? match(t, p) + 1 : p + 1;
        List<Token> r = t.subList(from, Math.min(p, t.size()));
        if (at(stop)) p++;
        return r;
    }

    private Stmt statement() {
        if (p >= t.size()) return new Stmt(Stmt.Kind.BLOCK, 0);
        Token k = t.get(p);
        int line = k.line();
        Stmt s;
        switch (k.isId() || k.is("{") ? k.text() : "") {
            case "{" -> {
                p++;
                s = new Stmt(Stmt.Kind.BLOCK, line);
                s.body = new ArrayList<>();
                while (p < t.size() && !at("}")) s.body.add(statement());
                p++;
            }
            case "if" -> {
                p++;
                s = new Stmt(Stmt.Kind.IF, line);
                s.expr = parens();
                s.body = List.of(statement());
                if (at("else")) { p++; s.otherwise = statement(); }
            }
            case "while" -> {
                p++;
                s = new Stmt(Stmt.Kind.WHILE, line);
                s.expr = parens();
                s.body = List.of(statement());
            }
            case "do" -> {
                p++;
                s = new Stmt(Stmt.Kind.DO, line);
                s.body = List.of(statement());
                if (at("while")) { p++; s.expr = parens(); }
                if (at(";")) p++;
            }
            case "for" -> {
                p++;
                s = new Stmt(Stmt.Kind.FOR, line);
                List<List<Token>> h = split(parens(), ";");
                s.init = h.size() > 0 ? h.get(0) : List.of();
                s.expr = h.size() > 1 ? h.get(1) : List.of();
                s.step = h.size() > 2 ? h.get(2) : List.of();
                s.body = List.of(statement());
            }
            case "switch" -> {
                p++;
                s = new Stmt(Stmt.Kind.SWITCH, line);
                s.expr = parens();
                s.body = List.of(statement());
            }
            case "case" -> { p++; s = new Stmt(Stmt.Kind.CASE, line); s.expr = until(":"); }
            case "default" -> { p++; s = new Stmt(Stmt.Kind.DEFAULT, line); until(":"); }
            case "break" -> { s = new Stmt(Stmt.Kind.BREAK, line); until(";"); }
            case "continue" -> { s = new Stmt(Stmt.Kind.CONTINUE, line); until(";"); }
            case "return" -> { p++; s = new Stmt(Stmt.Kind.RETURN, line); s.expr = until(";"); }
            case "goto" -> { p++; s = new Stmt(Stmt.Kind.GOTO, line); s.expr = until(";"); }
            default -> {
                if (k.isId() && p + 1 < t.size() && t.get(p + 1).is(":")) {
                    s = new Stmt(Stmt.Kind.LABEL, line);
                    s.expr = t.subList(p, p + 1);
                    p += 2;
                } else {
                    s = new Stmt(Stmt.Kind.EXPR, line);
                    int before = p;
                    s.expr = until(";");
                    if (p == before) p++; // never stall on unexpected input
                }
            }
        }
        return s;
    }

    static boolean opens(Token k) { return k.is("(") || k.is("[") || k.is("{"); }

    /** Index of the bracket closing the one at i, or the list size if it is missing. */
    static int match(List<Token> t, int i) {
        int depth = 0;
        for (; i < t.size(); i++) {
            Token k = t.get(i);
            if (opens(k)) depth++;
            else if (k.is(")") || k.is("]") || k.is("}")) { if (--depth == 0) return i; }
        }
        return t.size();
    }

    static List<List<Token>> split(List<Token> t, String sep) {
        List<List<Token>> out = new ArrayList<>();
        if (t.isEmpty()) return out;
        int from = 0;
        for (int i = 0; i < t.size(); i++) {
            if (opens(t.get(i))) i = match(t, i);
            else if (t.get(i).is(sep)) { out.add(t.subList(from, i)); from = i + 1; }
        }
        out.add(t.subList(Math.min(from, t.size()), t.size()));
        return out;
    }
}
