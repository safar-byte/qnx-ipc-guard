package ipcguard;

/** The QNX message-passing mistakes this tool looks for. */
enum Rule {
    IPC001("Client never gets a reply", true,
        "Call MsgReply() or MsgError() on this path before receiving again or returning.",
        "https://www.qnx.com/developers/docs/8.0/com.qnx.doc.neutrino.sys_arch/topic/ipc_Robust.html"),
    IPC002("Reply sent to a pulse", true,
        "Handle rcvid == 0 separately and skip the reply: a pulse has no waiting client.",
        "https://www.qnx.com/developers/docs/8.0/com.qnx.doc.neutrino.lib_ref/topic/m/msgreceive.html"),
    IPC003("Receive error not handled", false,
        "Check for rcvid == -1 and inspect errno before using the message or replying.",
        "https://www.qnx.com/developers/docs/8.0/com.qnx.doc.neutrino.lib_ref/topic/m/msgreceive.html"),
    IPC004("Unblock requests are ignored", false,
        "Handle _PULSE_CODE_UNBLOCK: find the waiting client and reply to it, or drop _NTO_CHF_UNBLOCK.",
        "https://www.qnx.com/developers/docs/8.0/com.qnx.doc.neutrino.getting_started/topic/s1_msg_ntochfunblock.html"),
    IPC005("Programs send to each other in a circle", true,
        "Keep sends going one way. For the return direction use MsgSendPulse() or MsgDeliverEvent(), which do not block.",
        "https://www.qnx.com/developers/docs/8.0/com.qnx.doc.neutrino.getting_started/topic/s1_msg_sendhierarchy.html"),
    IPC006("Client replied to twice", true,
        "Reply once per received message. Return or continue right after the first reply.",
        "https://www.qnx.com/developers/docs/8.0/com.qnx.doc.neutrino.lib_ref/topic/m/msgreply.html");

    final String title;
    final boolean error;
    final String fix;
    final String docs;

    Rule(String title, boolean error, String fix, String docs) {
        this.title = title; this.error = error; this.fix = fix; this.docs = docs;
    }

    String severity() { return error ? "error" : "warning"; }
}
