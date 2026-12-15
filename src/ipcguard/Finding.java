package ipcguard;

import java.util.List;

record Finding(Rule rule, SourceFile file, int line, String message, List<State.Trace> steps) { }
