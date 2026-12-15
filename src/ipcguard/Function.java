package ipcguard;

import java.util.List;

record Function(SourceFile file, String name, List<String> params, Stmt body, List<Token> tokens, int line, int endLine) {
    boolean isMain() { return name.equals("main"); }

    /** True when the name is declared inside this function, so it cannot outlive a return. */
    boolean declares(String var) {
        for (int i = 1; i < tokens.size(); i++) {
            if (!tokens.get(i).is(var)) continue;
            Token p = tokens.get(i - 1);
            return (p.isId() && !p.is("return") && !p.is("else")) || p.is(",");
        }
        return false;
    }
}
