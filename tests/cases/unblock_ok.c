int make_ok(void) { return ChannelCreate(_NTO_CHF_UNBLOCK); }
void on_pulse(int code) { if (code == _PULSE_CODE_UNBLOCK) release(); }
