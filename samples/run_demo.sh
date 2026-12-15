#!/bin/sh
# Run on the QNX target, as root, from the folder holding the programs:
#   sh run_demo.sh buggy     the nurse station hangs
#   sh run_demo.sh fixed     the nurse station gets an error at once
DIR=${1:-buggy}
slay -f pump alarm nurse 2>/dev/null
./$DIR/pump &
sleep 1
./$DIR/alarm &
sleep 1
echo "--- safe request"
./$DIR/nurse 120
echo "--- unsafe request"
./$DIR/nurse 900 &
sleep 2
echo "--- thread states two seconds later"
pidin | grep -E "STATE|pump|alarm|nurse"
slay -f nurse pump alarm 2>/dev/null
