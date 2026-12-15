package ipcguard;

import java.util.*;

/** Text, JSON, SARIF and HTML output. */
final class Reports {
    static String text(Project p, List<Finding> fs, boolean quiet) {
        StringBuilder b = new StringBuilder();
        if (!quiet) for (Finding f : fs) {
            b.append(String.format("%s:%d: %s: %s [%s]%n", f.file().path, f.line(), f.rule().severity(), f.rule().title, f.rule()));
            b.append("    ").append(f.message()).append('\n');
            for (State.Trace t : f.steps())
                b.append(String.format("      %s:%d  %s%n", SendGraph.shortName(t.file().path), t.line(), t.text()));
            b.append("    Fix: ").append(f.rule().fix).append("\n\n");
        }
        long e = fs.stream().filter(f -> f.rule().error).count();
        b.append(String.format("%d files, %d functions checked: %d error(s), %d warning(s)%n", p.files.size(), p.functions.size(), e, fs.size() - e));
        return b.toString();
    }

    static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 32) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    static String json(Project p, List<Finding> fs) {
        StringJoiner all = new StringJoiner(",\n", "{\"tool\":\"qnx-ipc-guard\",\"version\":\"" + Main.VERSION + "\",\"filesChecked\":" + p.files.size() + ",\"findings\":[\n", "\n]}\n");
        for (Finding f : fs) {
            StringJoiner s = new StringJoiner(",", "[", "]");
            for (State.Trace t : f.steps()) s.add("{\"file\":" + q(t.file().path) + ",\"line\":" + t.line() + ",\"text\":" + q(t.text()) + "}");
            all.add("{\"rule\":\"" + f.rule() + "\",\"severity\":\"" + f.rule().severity() + "\",\"title\":" + q(f.rule().title) + ",\"file\":" + q(f.file().path)
                + ",\"line\":" + f.line() + ",\"message\":" + q(f.message()) + ",\"fix\":" + q(f.rule().fix) + ",\"steps\":" + s + "}");
        }
        return all.toString();
    }

    private static String place(SourceFile f, int line, String text) {
        return "{\"physicalLocation\":{\"artifactLocation\":{\"uri\":" + q(f.path) + "},\"region\":{\"startLine\":" + line + "}}"
            + (text == null ? "" : ",\"message\":{\"text\":" + q(text) + "}") + "}";
    }

    static String sarif(List<Finding> fs) {
        StringJoiner rules = new StringJoiner(",", "[", "]"), res = new StringJoiner(",\n", "[", "]");
        for (Rule r : Rule.values())
            rules.add("{\"id\":\"" + r + "\",\"shortDescription\":{\"text\":" + q(r.title) + "},\"help\":{\"text\":" + q(r.fix) + "},\"helpUri\":" + q(r.docs)
                + ",\"defaultConfiguration\":{\"level\":\"" + r.severity() + "\"}}");
        for (Finding f : fs) {
            StringJoiner s = new StringJoiner(",", "[", "]");
            for (State.Trace t : f.steps()) s.add("{\"location\":" + place(t.file(), t.line(), t.text()) + "}");
            res.add("{\"ruleId\":\"" + f.rule() + "\",\"level\":\"" + f.rule().severity() + "\",\"message\":{\"text\":" + q(f.message() + " " + f.rule().fix)
                + "},\"locations\":[" + place(f.file(), f.line(), null) + "],\"codeFlows\":[{\"threadFlows\":[{\"locations\":" + s + "}]}]}");
        }
        return "{\"$schema\":\"https://json.schemastore.org/sarif-2.1.0.json\",\"version\":\"2.1.0\",\"runs\":[{\"tool\":{\"driver\":{\"name\":\"QNX IPC Guard\",\"version\":\""
            + Main.VERSION + "\",\"rules\":" + rules + "}},\"results\":" + res + "}]}\n";
    }

    static String h(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }

    static String html(Project p, SendGraph g, List<Finding> fs) {
        long e = fs.stream().filter(f -> f.rule().error).count();
        StringBuilder b = new StringBuilder(HEAD);
        b.append("<header><p class=tool>QNX IPC Guard</p><h1>").append(fs.isEmpty() ? "No message-passing problems found"
            : fs.size() + (fs.size() == 1 ? " place" : " places") + " where a message can go wrong").append("</h1><p>")
            .append(p.files.size()).append(" files and ").append(p.functions.size()).append(" functions checked. ")
            .append(e).append(e == 1 ? " error, " : " errors, ").append(fs.size() - e).append(fs.size() - e == 1 ? " warning." : " warnings.").append("</p></header>");
        if (!g.edges.isEmpty()) b.append("<section><h2>Who waits for whom</h2><p>Each arrow is a blocking send. Red arrows form a circle that can deadlock.</p>").append(graph(g, fs)).append("</section>");
        for (Finding f : fs) {
            b.append("<article class=").append(f.rule().severity()).append("><h2>").append(h(f.rule().title)).append("</h2><p class=where><b>")
                .append(f.rule().severity()).append("</b> ").append(f.rule()).append(" in ").append(h(f.file().path)).append(", line ").append(f.line()).append("</p><p>")
                .append(h(f.message())).append("</p><div class=cols><pre>");
            Map<Integer, Integer> marks = new HashMap<>();
            int n = 0, lo = f.line(), hi = f.line();
            for (State.Trace t : f.steps()) {
                n++;
                if (t.file() != f.file()) continue;
                marks.merge(t.line(), n, Math::min);
                lo = Math.min(lo, t.line()); hi = Math.max(hi, t.line());
            }
            boolean gap = false;
            for (int i = Math.max(1, lo - 1); i <= Math.min(f.file().lines.length, hi + 1); i++) {
                final int l = i;
                boolean near = l == f.line() || marks.keySet().stream().anyMatch(m -> Math.abs(m - l) <= 2);
                if (!near) { if (!gap) b.append("<span class=gap>   ...</span>"); gap = true; continue; }
                gap = false;
                b.append("<span class='").append(l == f.line() ? "hit" : marks.containsKey(l) ? "on" : "").append("'><i>").append(String.format("%4d", l))
                    .append("</i> ").append(h(f.file().line(l).replace("\t", "    "))).append("</span>");
            }
            b.append("</pre><ol>");
            for (State.Trace t : f.steps()) b.append("<li>").append(h(t.text())).append("<small>").append(h(SendGraph.shortName(t.file().path))).append(", line ").append(t.line()).append("</small></li>");
            b.append("</ol></div><p class=fix><b>Fix:</b> ").append(h(f.rule().fix)).append(" <a href=\"").append(f.rule().docs).append("\">QNX documentation</a></p></article>");
        }
        return b.append("</main></body></html>\n").toString();
    }

    private static String graph(SendGraph g, List<Finding> fs) {
        List<String> n = new ArrayList<>(g.programs);
        int w = 640, hgt = 320, r = 115;
        Map<String, double[]> at = new HashMap<>();
        for (int i = 0; i < n.size(); i++) {
            double a = -Math.PI / 2 + 2 * Math.PI * i / n.size();
            at.put(n.get(i), new double[]{w / 2.0 + Math.cos(a) * r * 1.8, hgt / 2.0 + Math.sin(a) * r});
        }
        Set<String> bad = new HashSet<>();
        for (Finding f : fs) if (f.rule() == Rule.IPC005) for (State.Trace t : f.steps()) bad.add(t.file().path + t.line());
        StringBuilder b = new StringBuilder("<svg viewBox='0 0 " + w + " " + hgt + "' role=img aria-label='Send graph'><defs>");
        for (String c : new String[]{"ok", "bad"}) b.append("<marker id=m").append(c).append(" class=").append(c).append(" viewBox='0 0 8 8' refX=7 refY=4 markerWidth=9 markerHeight=9 orient=auto><path d='M0 0L8 4L0 8z'/></marker>");
        b.append("</defs>");
        for (SendGraph.Edge e : g.edges) {
            double[] s = at.get(e.from()), t = at.get(e.to());
            if (s == t) continue;
            double dx = t[0] - s[0], dy = t[1] - s[1], len = Math.hypot(dx, dy), ux = dx / len, uy = dy / len;
            // Shift sideways so that A->B and B->A do not overlap; stop at the box edges.
            double ox = -uy * 9, oy = ux * 9, cut = Math.min(Math.abs(ux) < 1e-6 ? 1e9 : 78 / Math.abs(ux), Math.abs(uy) < 1e-6 ? 1e9 : 24 / Math.abs(uy));
            String c = bad.contains(e.file().path + e.line()) ? "bad" : "ok";
            b.append(String.format(Locale.ROOT, "<line class=%s x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' marker-end='url(#m%s)'/>", c,
                s[0] + ux * cut + ox, s[1] + uy * cut + oy, t[0] - ux * cut + ox, t[1] - uy * cut + oy, c));
        }
        for (String x : n) {
            double[] c = at.get(x);
            b.append(String.format(Locale.ROOT, "<rect x='%.1f' y='%.1f' width=150 height=40 rx=4 /><text x='%.1f' y='%.1f'>%s</text>", c[0] - 75, c[1] - 20, c[0], c[1] + 5, h(SendGraph.shortName(x))));
        }
        return b.append("</svg>").toString();
    }

    private static final String HEAD = """
        <!DOCTYPE html><html lang=en><head><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1"><title>QNX IPC Guard report</title><style>
        :root{--bg:#f3f5f4;--card:#fff;--ink:#17211f;--mute:#5b6865;--line:#d5dcda;--err:#b3261e;--warn:#8a5a00;--hit:#fbe3e0;--on:#eef3f1;--go:#1d6b5c}
        @media(prefers-color-scheme:dark){:root{--bg:#111716;--card:#1a2220;--ink:#e6eceb;--mute:#9aa8a5;--line:#313c39;--err:#ff8a80;--warn:#f0bd5b;--hit:#4a211e;--on:#24302d;--go:#6fd0bb}}
        *{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--ink);font:16px/1.5 system-ui,sans-serif}main{max-width:1080px;margin:auto;padding:32px 20px}
        h1{font-size:30px;line-height:1.2;margin:4px 0 8px}h2{font-size:20px;margin:0 0 4px}p{margin:8px 0}.tool{color:var(--go);font-weight:600;margin:0}
        section,article{background:var(--card);border:1px solid var(--line);border-radius:6px;padding:20px;margin:20px 0}.where{color:var(--mute);font-size:14px}.error .where b{color:var(--err)}.warning .where b{color:var(--warn)}
        .cols{display:grid;grid-template-columns:minmax(0,3fr) minmax(0,2fr);gap:20px;margin:14px 0}@media(max-width:760px){.cols{grid-template-columns:minmax(0,1fr)}}
        pre{margin:0;padding:10px 0;overflow-x:auto;border:1px solid var(--line);border-radius:4px;font:13px/1.55 ui-monospace,Consolas,monospace}pre span{display:block;padding:0 10px;min-height:1.55em;width:max-content;min-width:100%}pre i{color:var(--mute);font-style:normal}.on{background:var(--on)}.hit{background:var(--hit)}.gap{color:var(--mute)}
        ol{margin:0;padding-left:22px;font-size:15px}li{margin-bottom:8px;overflow-wrap:anywhere}small{display:block;color:var(--mute)}a{color:var(--go)}
        svg{display:block;width:100%;max-width:640px;margin:auto}rect{fill:var(--bg);stroke:var(--mute)}text{fill:var(--ink);text-anchor:middle;font:15px system-ui,sans-serif}line{stroke-width:2}line.ok{stroke:var(--mute)}line.bad{stroke:var(--err)}marker.ok{fill:var(--mute)}marker.bad{fill:var(--err)}
        </style></head><body><main>""";
}
