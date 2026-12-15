/* Alarm service. The fixed version of ../buggy/alarm.c */
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/dispatch.h>
#include "pump_protocol.h"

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
               (int)msg.req.value, (int)msg.req.current);
        fflush(stdout);
        MsgReply(rcvid, EOK, NULL, 0);
    }
}
