package ipcguard;

import java.util.*;

/** What each tracked receive id may hold at one point in the program. */
final class State {
    /** The possible meanings of a receive id, and what has happened to the client behind it. */
    enum Id { ERROR, PULSE, WAITING, REPLIED, HANDED_OFF }

    /** How execution got here. Shared tails keep this cheap. */
    record Trace(Trace prev, int depth, SourceFile file, int line, String text) {
        static Trace start(SourceFile f, int line, String text) { return new Trace(null, 1, f, line, text); }
        Trace then(SourceFile f, int line, String text) { return new Trace(this, depth + 1, f, line, text); }
        List<Trace> steps() {
            LinkedList<Trace> l = new LinkedList<>();
            for (Trace x = this; x != null; x = x.prev) l.addFirst(x);
            return l;
        }
    }

    final Map<String, EnumMap<Id, Trace>> vars = new LinkedHashMap<>();
    boolean dead;

    static State unreachable() { State s = new State(); s.dead = true; return s; }

    State copy() {
        State s = new State();
        s.dead = dead;
        vars.forEach((k, v) -> s.vars.put(k, v.clone()));
        return s;
    }

    static State join(State a, State b) { return join(a, b, false); }

    /** With merge set, steps that differ only because both branches lead on are dropped from the trace. */
    static State join(State a, State b, boolean merge) {
        if (a.dead) return b.copy();
        if (b.dead) return a.copy();
        State r = a.copy();
        b.vars.forEach((k, v) -> {
            EnumMap<Id, Trace> m = r.vars.computeIfAbsent(k, x -> new EnumMap<>(Id.class));
            v.forEach((id, tr) -> m.merge(id, tr, (x, y) -> merge ? common(x, y) : x));
        });
        return r;
    }

    private static Trace common(Trace a, Trace b) {
        Trace x = a, y = b;
        while (x != y) {
            if (x == null || y == null) return a;
            if (x.depth >= y.depth) x = x.prev; else y = y.prev;
        }
        return x == null ? a : x;
    }

    boolean sameFacts(State o) {
        if (dead != o.dead || !vars.keySet().equals(o.vars.keySet())) return false;
        return vars.entrySet().stream().allMatch(e -> e.getValue().keySet().equals(o.vars.get(e.getKey()).keySet()));
    }

    State keep(String var, Set<Id> ids) {
        State s = copy();
        EnumMap<Id, Trace> m = s.vars.get(var);
        if (s.dead || m == null) return s;
        m.keySet().retainAll(ids);
        return m.isEmpty() ? unreachable() : s;
    }

    State step(SourceFile f, int line, String text) {
        State s = copy();
        s.vars.values().forEach(m -> m.replaceAll((id, tr) -> tr.then(f, line, text)));
        return s;
    }
}
