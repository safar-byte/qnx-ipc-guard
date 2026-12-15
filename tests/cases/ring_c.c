int main(void) {
    name_attach_t *at = name_attach(NULL, "ring_c", 0);
    int next = name_open("ring_a", 0);
    MsgSend(next, &m, sizeof m, 0, 0);      /* EXPECT IPC005 */
}
