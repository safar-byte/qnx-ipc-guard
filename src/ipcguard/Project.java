package ipcguard;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** All files being checked, and the functions and constants found in them. */
final class Project {
    final List<SourceFile> files = new ArrayList<>();
    final List<Function> functions = new ArrayList<>();
    private final Map<String, List<Function>> byName = new HashMap<>();
    private final Map<String, List<Token>> defines = new HashMap<>();

    static Project load(List<String> paths) throws IOException {
        Project pr = new Project();
        TreeSet<Path> found = new TreeSet<>();
        for (String s : paths) {
            Path root = Path.of(s);
            if (!Files.exists(root)) throw new NoSuchFileException(s);
            try (Stream<Path> w = Files.walk(root)) {
                w.filter(Files::isRegularFile)
                 .filter(f -> f.equals(root) || f.toString().matches(".*\\.(c|h|cc|cpp|hpp)"))
                 .forEach(f -> found.add(f.normalize()));
            }
        }
        for (Path f : found)
            pr.add(new SourceFile(f.toString().replace('\\', '/'), new String(Files.readAllBytes(f), StandardCharsets.UTF_8)));
        return pr;
    }

    void add(SourceFile f) {
        files.add(f);
        f.defines.forEach(defines::putIfAbsent);
        for (Function fn : new Parser(f).functions()) {
            functions.add(fn);
            byName.computeIfAbsent(fn.name(), k -> new ArrayList<>()).add(fn);
        }
    }

    /** Looks in the caller's own file first, then accepts a match elsewhere only if it is unique. */
    Function resolve(String name, SourceFile from) {
        List<Function> l = byName.getOrDefault(name, List.of());
        for (Function f : l) if (f.file() == from) return f;
        return l.size() == 1 ? l.get(0) : null;
    }

    List<Token> define(String name, SourceFile from) {
        List<Token> own = from.defines.get(name);
        return own != null ? own : defines.get(name);
    }

    /** Resolves "text" or a macro that stands for it; null when unknown. */
    String string(List<Token> arg, SourceFile from) {
        for (int i = 0; i < 5 && arg != null && arg.size() == 1; i++) {
            Token k = arg.get(0);
            if (k.kind() == Token.Kind.STR) return k.text().substring(1, Math.max(1, k.text().length() - 1));
            if (!k.isId()) return null;
            arg = define(k.text(), from);
        }
        return null;
    }
}
