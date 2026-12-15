#!/system/bin/sh
D=/sdcard/capdir
rm -rf $D; mkdir -p $D
i=0
( while [ $i -lt 7 ]; do i=$((i+1)); screencap $D/a$i.raw; done ) &
sleep 0.6
input swipe 540 1500 540 800 300
wait
i=0
( while [ $i -lt 7 ]; do i=$((i+1)); screencap $D/b$i.raw; done ) &
sleep 0.6
input swipe 540 1500 540 900 300
wait
sleep 2
screencap -p $D/final.png
for f in $D/*.raw; do b=${f%.raw}; dd if=$f of=$b.top bs=4320 skip=100 count=1000 2>/dev/null; done
rm -f $D/*.raw