/* Nurse station: asks the pump for a new rate. Usage: nurse RATE */
#include <stdio.h>
#include <stdlib.h>
#include <sys/dispatch.h>
#include "pump_protocol.h"

int main(int argc, char *argv[])
{
    if (argc != 2) {
        fprintf(stderr, "usage: nurse RATE\n");
        return EXIT_FAILURE;
    }
    int coid = name_open(PUMP_NAME, 0);
    if (coid == -1) {
        perror("nurse: name_open");
        return EXIT_FAILURE;
    }
    request_t req = { .type = MSG_SET_RATE, .value = atoi(argv[1]) };
    reply_t reply = { 0 };

    printf("nurse: asking for %d ml/h\n", (int)req.value);
    fflush(stdout);
    if (MsgSend(coid, &req, sizeof req, &reply, sizeof reply) == -1) {
        perror("nurse: pump refused");
        name_close(coid);
        return EXIT_FAILURE;
    }
    printf("nurse: pump confirmed %d ml/h\n", (int)reply.rate);
    name_close(coid);
    return EXIT_SUCCESS;
}
