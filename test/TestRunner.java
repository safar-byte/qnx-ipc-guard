package ipcguard;

import java.util.*;

/** Runs the checker on tests/cases and compares it with the EXPECT comments, then checks the samples. */
public final class TestRunner {
    public static void main(String[] a) throws Exception {
        int bad = compare("tests/cases");
        bad += want("samples/buggy", List.of("IPC001", "IPC002", "IPC004", "IPC005", "IPC006"));
        bad += want("samples/fixed", List.of());
        // Broken input must never crash or hang the tool.
        String src = String.join("\n", Project.load(List.of("tests/cases/replies.c")).files.get(0).lines);
        Random r = new Random(7);
        for (int i = 0; i < 400; i++) {
            int x = r.nextInt(src.length()), y = Math.min(src.length(), x + r.nextInt(400));
            Project p = new Project();
            p.add(new SourceFile("fuzz.c", i % 2 == 0 ? src.substring(0, x) : src.substring(0, x) + src.substring(y)));
            SendGraph g = new SendGraph(p);
            Main.analyse(p, g);
        }
        System.out.println("ok    400 damaged files handled");
        System.out.println(bad == 0 ? "ALL TESTS PASSED" : bad + " FAILED");
        System.exit(bad == 0 ? 0 : 1);
    }

    static int compare(String dir) throws Exception {
        Project p = Project.load(List.of(dir));
        TreeSet<String> want = new TreeSet<>(), got = new TreeSet<>();
        for (SourceFile f : p.files)
            for (int i = 1; i <= f.lines.length; i++) {
                var m = java.util.regex.Pattern.compile("EXPECT (IPC\\d+)").matcher(f.line(i));
                while (m.find()) want.add(f.path + ":" + i + " " + m.group(1));
            }
        for (Finding f : Main.analyse(p, new SendGraph(p))) got.add(f.file().path + ":" + f.line() + " " + f.rule());
        int bad = 0;
        for (String s : want) { boolean hit = got.remove(s); System.out.println((hit ? "ok    " : "MISS  ") + s); if (!hit) bad++; }
        for (String s : got) { System.out.println("EXTRA " + s); bad++; }
        return bad;
    }

    static int want(String dir, List<String> rules) throws Exception {
        Project p = Project.load(List.of(dir));
        List<String> got = Main.analyse(p, new SendGraph(p)).stream().map(f -> f.rule().name()).sorted().toList();
        System.out.println((got.equals(rules) ? "ok    " : "FAIL  ") + dir + " " + got);
        return got.equals(rules) ? 0 : 1;
    }
}
