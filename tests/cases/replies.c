/* Each "EXPECT" marks a line that must be reported. Anything else reported is a failure. */
#include <sys/neutrino.h>
#define PULSE 0
#define CHECK(x) do { if (!(x)) return; } while (0)

void ok_textbook(int chid) {
    struct msg m;
    while (1) {
        int rcvid = MsgReceive(chid, &m, sizeof m, NULL);
        if (rcvid == -1) break;
        if (rcvid == 0) { switch (m.code) { case 1: break; default: ; } continue; }
        if (m.type == _IO_CONNECT) { MsgReply(rcvid, EOK, NULL, 0); continue; }
        if (m.type > _IO_BASE && m.type <= _IO_MAX) { MsgError(rcvid, ENOSYS); continue; }
        MsgReply(rcvid, EOK, 0, 0);
    }
}

void ok_positive_only(int chid) {
    int rcvid;
    while ((rcvid = MsgReceive(chid, &m, sizeof m, NULL)) != -1) {
        if (rcvid > 0) MsgReply(rcvid, 0, 0, 0);
    }
}

void ok_switch_on_id(int chid) {
    for (;;) {
        rcvid_t id = MsgReceive(chid, &m, sizeof m, NULL);
        switch (id) {
        case -1: return;
        case PULSE: break;
        default: MsgReply(id, 0, 0, 0);
        }
    }
}

void ok_goto(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (id <= 0) return;
    if (bad(&m)) goto fail;
    MsgReply(id, 0, 0, 0);
    return;
fail:
    MsgError(id, EINVAL);
}

void ok_ternary(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (id < 1) return;
    m.ok ? MsgReply(id, 0, 0, 0) : MsgError(id, EINVAL);
}

void ok_deferred(int chid) {
    for (;;) {
        int id = MsgReceive(chid, &m, sizeof m, 0);
        if (id <= 0) continue;
        queue[tail++].rcvid = id;
    }
}

void ok_struct_literal(int chid) {
    for (;;) {
        int id = MsgReceive(chid, &m, sizeof m, 0);
        if (id <= 0) continue;
        struct job j = { .rcvid = id, .n = 1 };
        push(&j);
    }
}

void ok_suppressed(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (id <= 0) return;
    /* ipc-guard: ignore IPC001 */
    if (m.type == 4) return;
    MsgReply(id, 0, 0, 0);
}

void ok_dowhile(int chid) {
    int id;
    do {
        id = MsgReceive(chid, &m, sizeof m, 0);
        if (id > 0) MsgReply(id, 0, 0, 0);
    } while (id != -1);
}

void bad_default(int chid) {
    for (;;) {
        int id = MsgReceive(chid, &m, sizeof m, 0);
        if (id <= 0) continue;
        switch (m.type) {
        case 1: MsgReply(id, 0, 0, 0); break;
        case 2: MsgError(id, EINVAL); break;
        default: break;                              /* EXPECT IPC001 */
        }
    }
}

void bad_no_default(int chid) {
    for (;;) {
        int id = MsgReceive(chid, &m, sizeof m, 0);
        if (id <= 0) continue;
        switch (m.type) {                            /* EXPECT IPC001 */
        case 1: MsgReply(id, 0, 0, 0); break;
        }
    }
}

void bad_early_return(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (id == -1) return;
    if (id == 0) return;
    if (m.len > 10)                                  /* EXPECT IPC001 */
        return;
    MsgReply(id, 0, 0, 0);
}

void bad_logged_only(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (id <= 0) return;                             /* EXPECT IPC001 */
    printf("got %d\n", id);
}

void bad_pulse(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (id == -1) return;
    MsgReply(id, 0, 0, 0);                           /* EXPECT IPC002 */
}

void bad_pulse_ge(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (id >= 0) MsgError(id, 1);                    /* EXPECT IPC002 */
}

void bad_error(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (!id) return;
    MsgReply(id, 0, 0, 0);                           /* EXPECT IPC003 */
}

void bad_twice(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (id <= 0) return;
    if (m.type == 1) MsgReply(id, 0, 0, 0);
    else MsgError(id, EINVAL);
    MsgReply(id, 0, 0, 0);                           /* EXPECT IPC006 */
}

static void answer(int who) { MsgReply(who, 0, 0, 0); }
static void maybe(int who, int n) {
    if (n > 3) return;                               /* EXPECT IPC001 */
    MsgReply(who, 0, 0, 0);
}
static void peek(int who) { MsgRead(who, buf, 4, 0); }

void ok_helper(int chid) {
    int id = MsgReceive(chid, &m, sizeof m, 0);
    if (id <= 0) return;
    answer(id);
}

void bad_helper(int chid) {
    for (;;) {
        int id = MsgReceive(chid, &m, sizeof m, 0);
        if (id > 0) maybe(id, m.n);
    }
}

void bad_helper_never(int chid) {
    for (;;) {
        int id = MsgReceive(chid, &m, sizeof m, 0);
        if (id <= 0) continue;
        peek(id);                                    /* EXPECT IPC001 */
    }
}

#if 0
void skipped(int chid) { int id = MsgReceive(chid, 0, 0, 0); MsgReply(id, 0, 0, 0); }
#endif
