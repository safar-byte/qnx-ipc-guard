package ipcguard;

import java.util.List;

/** A C statement. Only the parts needed to follow control flow are kept. */
final class Stmt {
    enum Kind { BLOCK, IF, WHILE, DO, FOR, SWITCH, CASE, DEFAULT, BREAK, CONTINUE, RETURN, GOTO, LABEL, EXPR }

    final Kind kind;
    final int line;
    List<Token> expr = List.of();   // condition, case label, returned value or expression
    List<Token> init = List.of();   // for-loops only
    List<Token> step = List.of();   // for-loops only
    List<Stmt> body = List.of();    // block contents, or the single loop/then branch
    Stmt otherwise;                 // else branch

    Stmt(Kind kind, int line) { this.kind = kind; this.line = line; }
}
