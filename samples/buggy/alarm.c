/* Alarm service, with bugs. Compare with ../fixed/alarm.c */
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/dispatch.h>
#include "pump_protocol.h"

/* BUG: the pump is blocked in its send to us, so it can never answer this. */
static int32_t ask_pump_rate(void)
{
    int coid = name_open(PUMP_NAME, 0);
    if (coid == -1) return -1;
    request_t ask = { .type = MSG_GET_RATE };
    reply_t reply = { .rate = -1 };
    MsgSend(coid, &ask, sizeof ask, &reply, sizeof reply);
    name_close(coid);
    return reply.rate;
}

int main(void)
{
    name_attach_t *attach = name_attach(NULL, ALARM_NAME, 0);
    if (attach == NULL) {
        perror("alarm: name_attach");
        return EXIT_FAILURE;
    }
    printf("alarm: ready\n");
    fflush(stdout);

    for (;;) {
        inbox_t msg;
        rcvid_t rcvid = MsgReceive(attach->chid, &msg, sizeof msg, NULL);
        if (rcvid == -1) continue;
        if (rcvid == 0) continue;   /* pulses need no reply */
        if (msg.type != MSG_RAISE_ALARM) {
            MsgError(rcvid, ENOSYS);
            continue;
        }
        printf("alarm: unsafe rate %d requested, pump is at %d\n",
               (int)msg.req.value, (int)ask_pump_rate());
        fflush(stdout);
        MsgReply(rcvid, EOK, NULL, 0);
    }
}
