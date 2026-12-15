/* Pump controller. The fixed version of ../buggy/pump.c */
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/dispatch.h>
#include "pump_protocol.h"

static int32_t current_rate;

static void raise_alarm(int32_t value)
{
    int coid = name_open(ALARM_NAME, 0);
    if (coid == -1) return;
    request_t alarm = { .type = MSG_RAISE_ALARM, .value = value,
                        .current = current_rate };  /* so the alarm need not ask back */
    MsgSend(coid, &alarm, sizeof alarm, NULL, 0);
    name_close(coid);
}

static void set_rate(rcvid_t rcvid, int32_t rate)
{
    if (rate < 0 || rate > MAX_RATE) {
        printf("pump: rejected unsafe rate %d\n", (int)rate);
        MsgError(rcvid, ERANGE);    /* free the client first */
        raise_alarm(rate);
        return;
    }
    current_rate = rate;
    reply_t reply = { .rate = current_rate };
    MsgReply(rcvid, EOK, &reply, sizeof reply);
}

int main(void)
{
    name_attach_t *attach = name_attach(NULL, PUMP_NAME, 0);
    if (attach == NULL) {
        perror("pump: name_attach");
        return EXIT_FAILURE;
    }
    printf("pump: ready\n");
    fflush(stdout);

    for (;;) {
        inbox_t msg;
        rcvid_t rcvid = MsgReceive(attach->chid, &msg, sizeof msg, NULL);
        if (rcvid == -1) {
            perror("pump: MsgReceive");
            continue;
        }
        if (rcvid == 0) continue;   /* a pulse: nobody is waiting */
        switch (msg.type) {
        case MSG_SET_RATE:
            set_rate(rcvid, msg.req.value);
            break;
        case MSG_GET_RATE: {
            reply_t reply = { .rate = current_rate };
            MsgReply(rcvid, EOK, &reply, sizeof reply);
            break;
        }
        default:
            MsgError(rcvid, ENOSYS);
            break;
        }
    }
}
