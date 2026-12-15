#!/system/bin/sh
D=/sdcard/capdir
rm -rf $D; mkdir -p $D
i=0
input swipe 540 1700 540 700 900 &
while [ $i -lt 10 ]; do i=$((i+1)); screencap $D/a$i.raw; done
wait
sleep 1
screencap -p $D/mid.png
input swipe 540 1700 540 700 900 &
while [ $i -lt 20 ]; do i=$((i+1)); screencap $D/a$i.raw; done
wait
sleep 2
screencap -p $D/final.png
for f in $D/*.raw; do b=${f%.raw}; dd if=$f of=$b.top bs=4320 skip=100 count=1000 2>/dev/null; done
rm -f $D/*.raw