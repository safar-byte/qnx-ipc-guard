/* A channel used only for pulses has no clients, so nothing here is wrong. */
void *watch(void *arg) {
    int ch = ChannelCreate(_NTO_CHF_UNBLOCK | _NTO_CHF_PRIVATE);
    while (1) {
        struct _pulse p;
        int id = MsgReceive(ch, &p, sizeof p, NULL);
        if (id == 0 && p.code == 3) break;
    }
    return NULL;
}
