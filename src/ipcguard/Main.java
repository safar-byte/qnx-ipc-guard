package ipcguard;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class Main {
    static final String VERSION = "1.0.0";
    private static final String USAGE = """
        QNX IPC Guard %s - finds QNX message-passing bugs before they hang a device

        Usage: java -jar ipc-guard.jar [options] <file or folder>...

          --html FILE      write a visual report
          --sarif FILE     write SARIF 2.1.0 for GitHub code scanning
          --json FILE      write JSON
          --fail-on LEVEL  error (default), warning or never
          --quiet          print only the summary
          --rules          list the checks

        Exit code: 0 clean, 1 problems found, 2 could not run.
        """.formatted(VERSION);

    public static void main(String[] args) { System.exit(run(args)); }

    static List<Finding> analyse(Project p, SendGraph g) {
        List<Finding> all = new ArrayList<>(new ReplyAnalyzer(p).run());
        all.addAll(g.findings);
        all.removeIf(f -> f.file().ignored(f.rule().name(), f.line()));
        all.sort(Comparator.comparing((Finding f) -> f.file().path).thenComparingInt(Finding::line).thenComparing(Finding::rule));
        return all;
    }

    static int run(String[] args) {
        List<String> paths = new ArrayList<>();
        Map<String, String> out = new LinkedHashMap<>();
        String failOn = "error";
        boolean quiet = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--html", "--sarif", "--json", "--fail-on" -> {
                    if (i + 1 >= args.length) return fail(args[i] + " needs a value");
                    if (args[i].equals("--fail-on")) failOn = args[++i]; else out.put(args[i], args[++i]);
                }
                case "--quiet" -> quiet = true;
                case "--rules" -> {
                    for (Rule r : Rule.values()) System.out.printf("%s  %-7s  %s%n", r, r.severity(), r.title);
                    return 0;
                }
                case "-h", "--help" -> { System.out.print(USAGE); return 0; }
                default -> {
                    if (args[i].startsWith("-")) return fail("unknown option " + args[i]);
                    paths.add(args[i]);
                }
            }
        }
        if (paths.isEmpty()) { System.err.print(USAGE); return 2; }
        if (!Set.of("error", "warning", "never").contains(failOn)) return fail("--fail-on must be error, warning or never");
        try {
            Project p = Project.load(paths);
            if (p.files.isEmpty()) return fail("no C files found");
            SendGraph g = new SendGraph(p);
            List<Finding> f = analyse(p, g);
            System.out.print(Reports.text(p, f, quiet));
            for (var e : out.entrySet()) {
                String body = switch (e.getKey()) {
                    case "--html" -> Reports.html(p, g, f);
                    case "--sarif" -> Reports.sarif(f);
                    default -> Reports.json(p, f);
                };
                Path file = Path.of(e.getValue());
                if (file.getParent() != null) Files.createDirectories(file.getParent());
                Files.writeString(file, body);
                System.out.println("Wrote " + file);
            }
            boolean errors = f.stream().anyMatch(x -> x.rule().error);
            return failOn.equals("never") ? 0 : errors || (failOn.equals("warning") && !f.isEmpty()) ? 1 : 0;
        } catch (NoSuchFileException e) {
            return fail("not found: " + e.getMessage());
        } catch (IOException e) {
            return fail(e.toString());
        }
    }

    private static int fail(String m) { System.err.println("ipc-guard: " + m); return 2; }
}
