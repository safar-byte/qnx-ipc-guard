#define FLAGS (_NTO_CHF_DISCONNECT | _NTO_CHF_UNBLOCK)
int make(void) { return ChannelCreate(FLAGS); }      /* EXPECT IPC004 */
int plain(void) { return ChannelCreate(_NTO_CHF_DISCONNECT); }
void answer_one(int id) { if (id > 0) MsgReply(id, 0, 0, 0); }
