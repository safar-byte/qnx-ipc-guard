package ipcguard;

/** One C token with the line it came from. */
record Token(Kind kind, String text, int line) {
    enum Kind { ID, NUM, STR, CHR, OP }

    boolean is(String s) { return text.equals(s) && kind != Kind.STR && kind != Kind.CHR; }
    boolean isId() { return kind == Kind.ID; }
}
