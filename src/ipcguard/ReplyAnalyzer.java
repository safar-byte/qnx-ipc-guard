package ipcguard;

import ipcguard.State.Id;
import ipcguard.State.Trace;
import java.util.*;

/**
 * Follows every path after MsgReceive() and checks what happens to the client.
 *
 * Each receive id holds a set of possible meanings (error, pulse, waiting client,
 * answered client, handed to other code). Conditions such as "rcvid == 0" narrow the
 * set, replies change it, and loops run until it stops growing. Calls to functions in
 * the project are followed, so a reply made in a helper counts.
 */
final class ReplyAnalyzer {
    private static final Set<String> RECEIVE = Set.of("MsgReceive", "MsgReceivev", "MsgReceive_r", "MsgReceivev_r");
    static final Set<String> REPLY = Set.of("MsgReply", "MsgReplyv", "MsgError", "MsgReply_r", "MsgReplyv_r", "MsgError_r");
    private static final Set<String> NEUTRAL = Set.of("MsgRead", "MsgReadv", "MsgRead_r", "MsgReadv_r", "MsgWrite", "MsgWritev",
        "MsgWrite_r", "MsgWritev_r", "MsgInfo", "MsgInfo_r", "MsgDeliverEvent", "MsgDeliverEvent_r", "MsgVerifyEvent",
        "MsgVerifyEvent_r", "MsgKeyData", "MsgKeyData_r", "ConnectClientInfo", "sizeof", "assert");
    private static final Set<String> NO_RETURN = Set.of("exit", "_exit", "_Exit", "abort", "quick_exit");

    private final Project project;
    private final Map<String, Finding> found = new LinkedHashMap<>();
    private final Set<String> notDouble = new HashSet<>();
    private final Map<String, Summary> summaries = new HashMap<>();

    /** What a helper does to a receive id. Trace steps beyond "depth" happened inside the helper. */
    private record Summary(Map<Id, Trace> out, int depth) { }

    ReplyAnalyzer(Project project) { this.project = project; }

    List<Finding> run() {
        for (Function f : project.functions) new Walker(f, null).run(new State());
        notDouble.forEach(found::remove);
        return new ArrayList<>(found.values());
    }

    private void report(Rule r, SourceFile f, int line, String key, String msg, Trace why) {
        found.putIfAbsent(r + "|" + f.path + "|" + key, new Finding(r, f, line, msg, why.steps()));
    }

    /** States when a condition is true and when it is false. */
    private record Split(State yes, State no) {
        State both() { return State.join(yes, no); }
    }

    private final class Walker {
        final Function fn;
        final String param;             // receive id passed in by a caller, if any
        State breaks = State.unreachable(), continues = State.unreachable(), returns = State.unreachable();
        final Map<String, State> labels = new HashMap<>();
        boolean labelsChanged;

        Walker(Function fn, String param) { this.fn = fn; this.param = param; }

        State run(State in) {
            State end;
            int guard = 0;
            do {
                labelsChanged = false;
                returns = State.unreachable();
                end = exec(fn.body(), in.copy());
            } while (labelsChanged && ++guard < 50);
            leave(end, fn.endLine());
            return returns;
        }

        /** Called on every way out of the function. */
        void leave(State s, int line) {
            if (s.dead) return;
            s.vars.forEach((v, ids) -> {
                Trace t = ids.get(Id.WAITING);
                // When main() returns the process ends and the kernel releases its clients.
                if (t != null && !v.equals(param) && !fn.isMain() && fn.declares(v))
                    missing(v, t, fn.file(), line, "the function returns");
            });
            returns = State.join(returns, s);
        }

        void missing(String var, Trace t, SourceFile f, int line, String how) {
            Trace receive = t.steps().get(0);
            // Point at the last decision taken, since that is where the reply is missing.
            report(Rule.IPC001, t.file(), t.line(), "recv" + receive.line() + receive.file().path,
                "The message received on line " + receive.line() + " is not answered on this path, so the client stays REPLY-blocked when "
                    + how + ".", t.then(f, line, how + " with no reply to '" + var + "'"));
        }

        State exec(Stmt s, State in) {
            if (in.dead && s.kind != Stmt.Kind.BLOCK && s.kind != Stmt.Kind.LABEL && !containsLabel(s)) return in;
            switch (s.kind) {
                case BLOCK: {
                    State st = in;
                    for (Stmt c : s.body) st = exec(c, st);
                    return st;
                }
                case EXPR: return eval(s.expr, in).both();
                case IF: {
                    Split c = eval(s.expr, in);
                    String q = text(s.expr);
                    State a = exec(s.body.get(0), c.yes.step(fn.file(), s.line, "'" + q + "' is true"));
                    State b = c.no.step(fn.file(), s.line, "'" + q + "' is false");
                    if (s.otherwise != null) b = exec(s.otherwise, b);
                    return State.join(a, b, true);
                }
                case WHILE: return loop(s, in, true);
                case DO: return loop(s, in, false);
                case FOR: return loop(s, eval(s.init, in).both(), true);
                case SWITCH: return doSwitch(s, in);
                case BREAK: breaks = State.join(breaks, in); return State.unreachable();
                case CONTINUE: continues = State.join(continues, in); return State.unreachable();
                case RETURN: {
                    State st = eval(s.expr, in).both();
                    String v = variable(s.expr);
                    if (v != null) handOff(st, v, s.line, "returned to the caller");
                    leave(st, s.line);
                    return State.unreachable();
                }
                case GOTO: {
                    String l = text(s.expr);
                    State old = labels.getOrDefault(l, State.unreachable()), now = State.join(old, in);
                    if (!now.sameFacts(old)) { labels.put(l, now); labelsChanged = true; }
                    return State.unreachable();
                }
                case LABEL: return State.join(in, labels.getOrDefault(text(s.expr), State.unreachable()));
                default: return in;
            }
        }

        private boolean containsLabel(Stmt s) {
            return s.kind == Stmt.Kind.LABEL || s.body.stream().anyMatch(this::containsLabel)
                || (s.otherwise != null && containsLabel(s.otherwise));
        }

        private State loop(Stmt s, State in, boolean testFirst) {
            State oldB = breaks, oldC = continues;
            State head = in, exit;
            breaks = State.unreachable();
            for (int i = 0; ; i++) {
                continues = State.unreachable();
                State end;
                if (testFirst) {
                    Split c = s.expr.isEmpty() ? new Split(head, State.unreachable()) : eval(s.expr, head);
                    exit = c.no;
                    end = State.join(continues, exec(s.body.get(0), c.yes));
                    end = eval(s.step, State.join(end, continues)).both();
                } else {
                    end = exec(s.body.get(0), head);
                    Split c = eval(s.expr, State.join(end, continues));
                    exit = c.no;
                    end = c.yes;
                }
                State next = State.join(head, end);
                if (next.sameFacts(head) || i > 50) break;
                head = next;
            }
            State out = State.join(exit, breaks);
            breaks = oldB;
            continues = oldC;
            return out;
        }

        private State doSwitch(Stmt s, State in) {
            State start = eval(s.expr, in).both();
            String var = variable(s.expr), q = text(s.expr);
            State oldB = breaks;
            breaks = State.unreachable();
            List<Stmt> items = s.body.get(0).kind == Stmt.Kind.BLOCK ? s.body.get(0).body : s.body;
            // What is left for "default", after taking out the values that have their own case.
            State rest = start;
            boolean hasDefault = false;
            for (Stmt c : items) {
                if (c.kind == Stmt.Kind.DEFAULT) hasDefault = true;
                if (c.kind == Stmt.Kind.CASE && var != null) rest = compare(rest, var, "==", number(c.expr)).no;
            }
            State cur = State.unreachable();
            for (Stmt c : items) {
                if (c.kind == Stmt.Kind.CASE) {
                    State hit = var == null ? start : compare(start, var, "==", number(c.expr)).yes;
                    cur = State.join(cur, hit.step(fn.file(), c.line, "case " + text(c.expr)));
                } else if (c.kind == Stmt.Kind.DEFAULT) {
                    cur = State.join(cur, rest.step(fn.file(), c.line, "default case of '" + q + "'"));
                } else cur = exec(c, cur);
            }
            State out = State.join(cur, breaks);
            if (!hasDefault) out = State.join(out, rest.step(fn.file(), s.line, "no case matches '" + q + "'"));
            breaks = oldB;
            return out;
        }

        // ---- expressions ----

        private Split eval(List<Token> e, State in) {
            e = strip(e);
            if (e.isEmpty() || in.dead) return new Split(in, in);

            int i = top(e, ",");
            if (i >= 0) return eval(e.subList(i + 1, e.size()), eval(e.subList(0, i), in).both());

            i = top(e, "=");
            if (i > 0) return assign(e.subList(0, i), e.subList(i + 1, e.size()), in);

            i = top(e, "?");
            int colon = i < 0 ? -1 : lastTop(e, ":");
            if (i >= 0 && colon > i) {
                Split c = eval(e.subList(0, i), in);
                Split a = eval(e.subList(i + 1, colon), c.yes), b = eval(e.subList(colon + 1, e.size()), c.no);
                return new Split(State.join(a.yes, b.yes), State.join(a.no, b.no));
            }
            i = top(e, "||");
            if (i >= 0) {
                Split a = eval(e.subList(0, i), in), b = eval(e.subList(i + 1, e.size()), a.no);
                return new Split(State.join(a.yes, b.yes), b.no);
            }
            i = top(e, "&&");
            if (i >= 0) {
                Split a = eval(e.subList(0, i), in), b = eval(e.subList(i + 1, e.size()), a.yes);
                return new Split(b.yes, State.join(a.no, b.no));
            }
            for (String op : new String[]{"==", "!=", "<=", ">=", "<", ">"}) {
                i = top(e, op);
                if (i <= 0) continue;
                List<Token> l = e.subList(0, i), r = e.subList(i + 1, e.size());
                State st = eval(r, eval(l, in).both()).both();
                String v = subject(l);
                if (v != null && st.vars.containsKey(v)) return compare(st, v, op, number(r));
                v = subject(r);
                if (v != null && st.vars.containsKey(v)) return compare(st, v, flip(op), number(l));
                return new Split(st, st);
            }
            if (e.get(0).is("!")) {
                Split s = eval(e.subList(1, e.size()), in);
                return new Split(s.no, s.yes);
            }
            State st = calls(e, in);
            String v = variable(e);
            if (v != null && st.vars.containsKey(v)) return compare(st, v, "!=", 0);
            Integer n = number(e);
            if (n == null && e.size() == 1 && e.get(0).is("true")) n = 1;
            if (n == null && e.size() == 1 && e.get(0).is("false")) n = 0;
            if (n != null) return n != 0 ? new Split(st, State.unreachable()) : new Split(State.unreachable(), st);
            return new Split(st, st);
        }

        private Split assign(List<Token> left, List<Token> right, State in) {
            State st = eval(right, calls(left, in)).both().copy();
            String v = target(left);
            List<Token> r = uncast(strip(right));
            int line = left.get(0).line();
            if (!r.isEmpty() && r.get(0).is("{")) {
                for (String x : List.copyOf(st.vars.keySet())) if (mentions(r, x)) handOff(st, x, line, "stored for later");
                return new Split(st, st);
            }
            if (v != null && r.size() > 2 && RECEIVE.contains(r.get(0).text()) && r.get(1).is("(") && Parser.match(r, 1) == r.size() - 1) {
                EnumMap<Id, Trace> old = st.vars.get(v);
                if (old != null && old.containsKey(Id.WAITING))
                    missing(v, old.get(Id.WAITING), fn.file(), line, "the server waits for the next message");
                Trace t = Trace.start(fn.file(), line, r.get(0).text() + "() stores the receive id in '" + v + "'");
                EnumMap<Id, Trace> m = new EnumMap<>(Id.class);
                m.put(Id.ERROR, t); m.put(Id.PULSE, t);
                if (!pulseOnly(r)) m.put(Id.WAITING, t);
                st.vars.put(v, m);
                return compare(st, v, "!=", 0);
            }
            String src = variable(r);
            if (src != null) {
                if (src.equals(v)) return new Split(st, st);
                handOff(st, src, line, "copied to '" + text(left) + "'");
            }
            if (v != null) st.vars.remove(v);
            return new Split(st, st);
        }

        /** A buffer declared as a bare "struct _pulse" has no room for messages, so no client is expected. */
        private boolean pulseOnly(List<Token> receive) {
            List<List<Token>> args = Parser.split(receive.subList(2, receive.size() - 1), ",");
            if (args.size() < 2 || args.get(1).isEmpty()) return false;
            String buffer = args.get(1).get(args.get(1).size() - 1).text();
            List<Token> t = fn.tokens();
            for (int i = 2; i < t.size(); i++)
                if (t.get(i).is(buffer) && t.get(i - 1).is("_pulse") && t.get(i - 2).is("struct")) return true;
            return false;
        }

        /** Applies every function call inside an expression, innermost first. */
        private State calls(List<Token> e, State in) {
            State st = in;
            for (int i = 0; i < e.size(); i++) {
                if (!Parser.opens(e.get(i))) continue;
                int close = Math.min(Parser.match(e, i), e.size());
                List<Token> inner = e.subList(i + 1, close);
                if (e.get(i).is("{")) {
                    st = st.copy();
                    for (String x : List.copyOf(st.vars.keySet())) if (mentions(inner, x)) handOff(st, x, e.get(i).line(), "stored for later");
                } else {
                    List<List<Token>> args = Parser.split(inner, ",");
                    for (List<Token> a : args) st = eval(a, st).both();
                    if (i > 0 && e.get(i).is("(") && e.get(i - 1).isId() && !st.dead) st = call(e.get(i - 1), args, st.copy());
                }
                i = close;
            }
            return st;
        }

        private State call(Token name, List<List<Token>> args, State st) {
            String f = name.text();
            int line = name.line();
            if (NO_RETURN.contains(f)) return State.unreachable();
            if (f.equals("pthread_exit")) { leave(st, line); return State.unreachable(); }
            if (NEUTRAL.contains(f) || RECEIVE.contains(f)) return st;
            if (REPLY.contains(f)) {
                String v = args.isEmpty() ? null : variable(args.get(0));
                EnumMap<Id, Trace> m = v == null ? null : st.vars.get(v);
                if (m != null) reply(f, v, m, line);
                return st;
            }
            // A receive id printed after a format string is only being logged.
            boolean logging = args.stream().anyMatch(a -> a.size() == 1 && a.get(0).kind() == Token.Kind.STR);
            Function callee = project.resolve(f, fn.file());
            for (int i = 0; i < args.size(); i++) {
                for (String v : List.copyOf(st.vars.keySet())) {
                    boolean direct = v.equals(variable(args.get(i)));
                    boolean address = args.get(i).size() > 1 && args.get(i).get(0).is("&") && v.equals(variable(args.get(i).subList(1, args.get(i).size())));
                    if (direct && callee != null && i < callee.params().size()) follow(callee, i, v, st, line);
                    else if ((direct && !logging) || address) handOff(st, v, line, "passed to " + f + "()");
                }
            }
            return st;
        }

        private void reply(String f, String v, EnumMap<Id, Trace> m, int line) {
            String key = line + v;
            // One missing check can affect many replies, so errors and pulses are reported once per receive.
            Trace from = m.values().iterator().next().steps().get(0);
            String once = from.file().path + from.line();
            if (m.containsKey(Id.PULSE))
                report(Rule.IPC002, fn.file(), line, once, f + "() can run when '" + v + "' is 0, which means a pulse arrived. A pulse has no client to reply to.",
                    m.get(Id.PULSE).then(fn.file(), line, f + "() is called with '" + v + "' equal to 0"));
            if (m.containsKey(Id.ERROR))
                report(Rule.IPC003, fn.file(), line, once, f + "() can run after the receive failed, when '" + v + "' is not a valid receive id.",
                    m.get(Id.ERROR).then(fn.file(), line, f + "() is called with an invalid '" + v + "'"));
            if (m.containsKey(Id.WAITING)) notDouble.add(Rule.IPC006 + "|" + fn.file().path + "|" + key);
            else if (m.containsKey(Id.REPLIED))
                report(Rule.IPC006, fn.file(), line, key, "The client behind '" + v + "' has already been replied to, so this " + f + "() fails.",
                    m.get(Id.REPLIED).then(fn.file(), line, f + "() is called again"));
            Trace t = m.remove(Id.WAITING);
            if (t != null) m.put(Id.REPLIED, t.then(fn.file(), line, f + "() answers the client"));
        }

        private void follow(Function callee, int index, String v, State st, int line) {
            EnumMap<Id, Trace> out = new EnumMap<>(Id.class);
            String p = callee.params().get(index);
            st.vars.get(v).forEach((id, t) -> {
                Trace in = t.then(fn.file(), line, "'" + v + "' is passed to " + callee.name() + "()");
                String key = callee.file().path + "|" + callee.line() + "|" + index + "|" + id;
                Summary r = summaries.get(key);
                if (r == null) {
                    summaries.put(key, new Summary(Map.of(Id.HANDED_OFF, in), in.depth())); // stops endless recursion
                    State s = new State();
                    EnumMap<Id, Trace> m = new EnumMap<>(Id.class);
                    m.put(id, in);
                    s.vars.put(p, m);
                    State end = new Walker(callee, p).run(s);
                    r = new Summary(end.dead ? Map.of() : end.vars.getOrDefault(p, new EnumMap<>(Map.of(Id.HANDED_OFF, in))), in.depth());
                    summaries.put(key, r);
                }
                for (var e : r.out.entrySet()) {
                    // If the helper never changes the id, its internal branches are not worth showing.
                    Trace t2 = e.getKey() == id && r.out.size() == 1 ? in : rebase(in, e.getValue(), r.depth);
                    out.putIfAbsent(e.getKey(), t2);
                }
            });
            if (out.isEmpty()) st.dead = true; else st.vars.put(v, out);
        }

        /** Moves the steps taken inside a helper onto the path of the current caller. */
        private Trace rebase(Trace base, Trace t, int depth) {
            for (Trace x : t.steps().subList(depth, t.depth())) base = base.then(x.file(), x.line(), x.text());
            return base;
        }

        private void handOff(State st, String v, int line, String how) {
            EnumMap<Id, Trace> m = st.vars.get(v);
            if (m == null) return;
            Trace t = m.remove(Id.WAITING);
            if (t != null) m.put(Id.HANDED_OFF, t.then(fn.file(), line, "receive id " + how));
        }

        // ---- helpers ----

        private Split compare(State st, String v, String op, Integer n) {
            if (n == null || n < -1 || n > 1) return new Split(st, st);
            EnumSet<Id> yes = EnumSet.noneOf(Id.class);
            // Real receive ids are positive; 2 stands for any of them.
            for (Id id : Id.values()) {
                int x = id == Id.ERROR ? -1 : id == Id.PULSE ? 0 : 2;
                boolean hit = switch (op) {
                    case "==" -> x == n; case "!=" -> x != n; case "<" -> x < n;
                    case ">" -> x > n; case "<=" -> x <= n; default -> x >= n;
                };
                if (hit) yes.add(id);
            }
            return new Split(st.keep(v, yes), st.keep(v, EnumSet.complementOf(yes)));
        }

        /** The variable being tested, looking through "(rcvid = MsgReceive(...))". */
        private String subject(List<Token> e) {
            e = strip(e);
            int i = top(e, "=");
            return i > 0 ? target(e.subList(0, i)) : variable(e);
        }

        private Integer number(List<Token> e) {
            e = uncast(strip(e));
            int sign = 1;
            if (e.size() == 2 && e.get(0).is("-")) { sign = -1; e = e.subList(1, 2); }
            if (e.size() != 1) return null;
            Token k = e.get(0);
            if (k.is("EOK") || k.is("NULL")) return 0;
            if (k.isId()) {
                List<Token> d = project.define(k.text(), fn.file());
                return d == null || d.size() > 4 || d.contains(k) ? null : literal(strip(d));
            }
            Integer n = literal(e);
            return n == null ? null : sign * n;
        }

        private Integer literal(List<Token> e) {
            int sign = 1;
            if (e.size() == 2 && e.get(0).is("-")) { sign = -1; e = e.subList(1, 2); }
            if (e.size() != 1 || e.get(0).kind() != Token.Kind.NUM) return null;
            try { return sign * Integer.decode(e.get(0).text().replaceAll("[uUlL]+$", "")); }
            catch (NumberFormatException x) { return null; }
        }
    }

    private static String flip(String op) {
        return switch (op) { case "<" -> ">"; case ">" -> "<"; case "<=" -> ">="; case ">=" -> "<="; default -> op; };
    }

    private static List<Token> strip(List<Token> e) {
        while (e.size() >= 2 && e.get(0).is("(") && Parser.match(e, 0) == e.size() - 1) e = e.subList(1, e.size() - 1);
        return e;
    }

    /** Drops a leading cast such as (int) or (struct job *). */
    private static List<Token> uncast(List<Token> e) {
        while (e.size() > 3 && e.get(0).is("(")) {
            int c = Parser.match(e, 0);
            if (c + 1 >= e.size() || !e.subList(1, c).stream().allMatch(k -> k.isId() || k.is("*"))) break;
            if (!e.get(c + 1).isId() && !e.get(c + 1).is("(")) break;
            e = strip(e.subList(c + 1, e.size()));
        }
        return e;
    }

    /** "rcvid" or "ctx->rcvid" as text; null when the expression is anything else. */
    private static String variable(List<Token> e) {
        e = uncast(strip(e));
        if (e.isEmpty() || e.size() % 2 == 0) return null;
        for (int i = 0; i < e.size(); i++)
            if (i % 2 == 0 ? !e.get(i).isId() : !(e.get(i).is(".") || e.get(i).is("->"))) return null;
        return text(e);
    }

    /** The name being assigned to, ignoring a declaration's type. */
    static String target(List<Token> left) {
        int i = left.size() - 1;
        if (i < 0 || !left.get(i).isId()) return null;
        while (i >= 2 && (left.get(i - 1).is(".") || left.get(i - 1).is("->")) && left.get(i - 2).isId()) i -= 2;
        if (i > 0 && (left.get(i - 1).is(".") || left.get(i - 1).is("->"))) return null;
        return text(left.subList(i, left.size()));
    }

    private static boolean mentions(List<Token> e, String v) { return e.stream().anyMatch(k -> k.is(v)); }

    private static int top(List<Token> e, String op) {
        for (int i = 0; i < e.size(); i++) {
            if (e.get(i).is(op)) return i;
            if (Parser.opens(e.get(i))) i = Parser.match(e, i);
        }
        return -1;
    }

    private static int lastTop(List<Token> e, String op) {
        int r = -1;
        for (int i = 0; i < e.size(); i++) {
            if (e.get(i).is(op)) r = i;
            if (Parser.opens(e.get(i))) i = Parser.match(e, i);
        }
        return r;
    }

    static String text(List<Token> e) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < e.size(); i++) {
            String k = e.get(i).text();
            boolean tight = i == 0 || k.matches("[.)\\],(\\[]|->") || e.get(i - 1).text().matches("[.(\\[!&]|->");
            if (k.equals("(") && i > 0 && !e.get(i - 1).isId() && !e.get(i - 1).is("(")) tight = false;
            if (i > 0 && e.get(i - 1).is("-") && (i == 1 || e.get(i - 2).kind() == Token.Kind.OP && !e.get(i - 2).is(")"))) tight = true;
            b.append(tight ? "" : " ").append(k);
        }
        String s = b.toString();
        return s.length() > 70 ? s.substring(0, 67) + "..." : s;
    }
}
