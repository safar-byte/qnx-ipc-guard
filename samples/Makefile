# Build the demo programs for QNX 8.0.
#   source ~/qnx800/qnxsdp-env.sh && make              (x86_64, for QEMU/VMware/VirtualBox)
#   make TARGET=gcc_ntoaarch64le                       (Raspberry Pi 4/5)
TARGET ?= gcc_ntox86_64
CC      = qcc -V$(TARGET)
CFLAGS  = -Wall -Wextra -O1 -g
PROGS   = pump alarm nurse sensor
OUT     = out/$(TARGET)

all: $(PROGS:%=$(OUT)/buggy/%) $(PROGS:%=$(OUT)/fixed/%)

$(OUT)/buggy/%: buggy/%.c buggy/pump_protocol.h
	@mkdir -p $(@D)
	$(CC) $(CFLAGS) -o $@ $<

$(OUT)/fixed/%: fixed/%.c fixed/pump_protocol.h
	@mkdir -p $(@D)
	$(CC) $(CFLAGS) -o $@ $<

clean:
	rm -rf out
.PHONY: all clean
