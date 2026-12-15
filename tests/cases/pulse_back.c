/* Sends to ring_a and is told back by pulse, so there is no circle here. */
int main(void) {
    name_attach_t *at = name_attach(NULL, "watcher", 0);
    int c = name_open("ring_a", 0);
    MsgSendPulse(c, -1, 5, 0);
}
