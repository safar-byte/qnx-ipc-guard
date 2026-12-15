/* Bubble sensor: a reader thread waits until a reading is ready. With bugs. */
#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>
#include "pump_protocol.h"

static int chid;

static void *reader(void *arg)
{
    (void)arg;
    int coid = ConnectAttach(0, 0, chid, _NTO_SIDE_CHANNEL, 0);
    request_t ask = { .type = MSG_GET_RATE };
    reply_t reply = { 0 };
    if (MsgSend(coid, &ask, sizeof ask, &reply, sizeof reply) != -1)
        printf("sensor: reading %d\n", (int)reply.rate);
    ConnectDetach(coid);
    return NULL;
}

int main(void)
{
    /* BUG: asks for unblock pulses but treats them like any other pulse */
    chid = ChannelCreate(_NTO_CHF_UNBLOCK | _NTO_CHF_PRIVATE);
    if (chid == -1) {
        perror("sensor: ChannelCreate");
        return EXIT_FAILURE;
    }
    pthread_t tid;
    pthread_create(&tid, NULL, reader, NULL);

    inbox_t msg;
    rcvid_t rcvid = MsgReceive(chid, &msg, sizeof msg, NULL);
    if (rcvid > 0) {
        reply_t reply = { .rate = 7 };
        MsgReply(rcvid, EOK, &reply, sizeof reply);
        MsgReply(rcvid, EOK, &reply, sizeof reply);     /* BUG: second reply */
    }
    pthread_join(tid, NULL);
    ChannelDestroy(chid);
    return EXIT_SUCCESS;
}
