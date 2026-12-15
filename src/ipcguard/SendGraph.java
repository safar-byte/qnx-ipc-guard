package ipcguard;

import java.util.*;

/**
 * Works out which program sends blocking messages to which, using the names given to
 * name_attach() and name_open(), and finds circles. A program is everything reachable
 * from one main(). Also checks each channel's unblock handling.
 */
final class SendGraph {
    record Edge(String from, String to, String service, SourceFile file, int line) { }

    private static final Set<String> SEND = Set.of("MsgSend", "MsgSendv", "MsgSendsv", "MsgSendvs", "MsgSend_r", "MsgSendv_r",
        "MsgSendsv_r", "MsgSendvs_r", "MsgSendnc", "MsgSendvnc", "MsgSendsvnc", "MsgSendvsnc");

    private final Project project;
    final Set<String> programs = new LinkedHashSet<>();
    final List<Edge> edges = new ArrayList<>();
    final List<Finding> findings = new ArrayList<>();

    private record Call(String name, List<List<Token>> args, String target, Function fn, int line) { }

    SendGraph(Project project) { this.project = project; build(); cycles(); unblock(); }

    private void build() {
        Map<String, String> owner = new HashMap<>();
        List<Edge> opens = new ArrayList<>();
        for (Function main : project.functions) {
            if (!main.isMain()) continue;
            String prog = main.file().path;
            List<Call> calls = new ArrayList<>();
            for (Function f : reachable(main)) calls.addAll(calls(f));
            List<Call> sends = calls.stream().filter(c -> SEND.contains(c.name) && !c.args.isEmpty()).toList();
            for (Call c : calls) {
                if (c.name.equals("name_attach") && c.args.size() > 1) {
                    String s = project.string(c.args.get(1), c.fn.file());
                    if (s != null) { owner.put(s, prog); programs.add(prog); }
                } else if (c.name.equals("name_open") && !c.args.isEmpty()) {
                    String s = project.string(c.args.get(0), c.fn.file());
                    if (s == null) continue;
                    programs.add(prog);
                    // Opening a name is harmless; only a blocking send over it creates an edge.
                    Call use = sends.stream().filter(x -> x.fn == c.fn && same(x, c)).findFirst()
                        .orElse(sends.stream().filter(x -> x.fn != c.fn && same(x, c)).findFirst().orElse(null));
                    if (use != null) opens.add(new Edge(prog, null, s, use.fn.file(), use.line));
                }
            }
        }
        for (Edge e : opens) {
            String to = owner.get(e.service);
            if (to != null && edges.stream().noneMatch(x -> x.from.equals(e.from) && x.to.equals(to)))
                edges.add(new Edge(e.from, to, e.service, e.file, e.line));
        }
    }

    private static boolean same(Call send, Call open) {
        return open.target != null && open.target.equals(ReplyAnalyzer.text(send.args.get(0)));
    }

    private Collection<Function> reachable(Function main) {
        Set<Function> seen = new LinkedHashSet<>(List.of(main));
        Deque<Function> todo = new ArrayDeque<>(seen);
        while (!todo.isEmpty()) {
            Function f = todo.pop();
            for (Token k : f.tokens()) {
                if (!k.isId() || k.is("main")) continue;
                Function g = project.resolve(k.text(), f.file()); // also catches pthread_create() callbacks
                if (g != null && seen.add(g)) todo.push(g);
            }
        }
        return seen;
    }

    private List<Call> calls(Function f) {
        List<Call> out = new ArrayList<>();
        List<Token> t = f.tokens();
        for (int i = 0; i + 1 < t.size(); i++) {
            if (!t.get(i).isId() || !t.get(i + 1).is("(")) continue;
            int close = Math.min(Parser.match(t, i + 1), t.size());
            String target = null;
            if (i > 1 && t.get(i - 1).is("=")) {
                int from = i - 2;
                while (from > 0 && !t.get(from - 1).is(";") && !Parser.opens(t.get(from - 1)) && !t.get(from - 1).is("}")) from--;
                target = ReplyAnalyzer.target(t.subList(from, i - 1));
            }
            out.add(new Call(t.get(i).text(), Parser.split(t.subList(i + 2, close), ","), target, f, t.get(i).line()));
        }
        return out;
    }

    private void cycles() {
        Set<Set<String>> seen = new HashSet<>();
        for (String p : programs) search(p, p, new ArrayList<>(), seen);
    }

    private void search(String start, String at, List<Edge> path, Set<Set<String>> seen) {
        for (Edge e : edges) {
            if (!e.from.equals(at) || e.from.equals(e.to)) continue;
            path.add(e);
            if (e.to.equals(start)) {
                Set<String> members = new HashSet<>();
                path.forEach(x -> members.add(x.from));
                if (seen.add(members)) cycle(List.copyOf(path));
            } else if (path.stream().noneMatch(x -> x.from.equals(e.to))) search(start, e.to, path, seen);
            path.remove(path.size() - 1);
        }
    }

    private void cycle(List<Edge> path) {
        StringBuilder names = new StringBuilder(shortName(path.get(0).from));
        State.Trace t = null;
        for (Edge e : path) {
            names.append(" -> ").append(shortName(e.to));
            String s = shortName(e.from) + " blocks in a send to \"" + e.service + "\", served by " + shortName(e.to);
            t = t == null ? State.Trace.start(e.file, e.line, s) : t.then(e.file, e.line, s);
        }
        Edge last = path.get(path.size() - 1);
        findings.add(new Finding(Rule.IPC005, last.file, last.line,
            "Blocking sends form a circle: " + names + ". If each is waiting for the next, none can reply.", t.steps()));
    }

    private void unblock() {
        for (Function f : project.functions) {
            for (Call c : calls(f)) {
                if (!c.name.equals("ChannelCreate") || c.args.isEmpty() || !hasFlag(c.args.get(0), f.file(), 0)) continue;
                if (f.file().tokens.stream().anyMatch(k -> k.is("_PULSE_CODE_UNBLOCK"))) continue;
                // A file that never replies has no waiting clients to release.
                if (f.file().tokens.stream().noneMatch(k -> ReplyAnalyzer.REPLY.contains(k.text()))) continue;
                findings.add(new Finding(Rule.IPC004, f.file(), c.line,
                    "This channel asks for unblock pulses, but the file never handles _PULSE_CODE_UNBLOCK. A client that times out or is killed stays blocked until the server replies.",
                    List.of(State.Trace.start(f.file(), c.line, "channel created with _NTO_CHF_UNBLOCK"))));
            }
        }
    }

    private boolean hasFlag(List<Token> e, SourceFile f, int depth) {
        for (Token k : e) {
            if (k.is("_NTO_CHF_UNBLOCK")) return true;
            List<Token> d = k.isId() && depth < 4 ? project.define(k.text(), f) : null;
            if (d != null && hasFlag(d, f, depth + 1)) return true;
        }
        return false;
    }

    static String shortName(String path) {
        return path.substring(path.lastIndexOf('/') + 1).replaceFirst("\\.\\w+$", "");
    }
}
