set -x
A=it.rilievi.cantiere; mkdir -p foto
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb shell settings put global hide_error_dialogs 1; sleep 25; adb shell input keyevent 3; sleep 2; adb logcat -c
s(){ sleep ${2:-1.5}; adb exec-out screencap -p > foto/$1.png; }
# Tocca l'elemento con il testo dato.
t(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml > u.xml; P=$(python3 - "$1" <<'P'
import re,sys
x=open("u.xml",encoding="utf8").read()
for n in re.findall(r"<node[^>]*>",x):
    if f'text="{sys.argv[1]}"' in n or f'content-desc="{sys.argv[1]}"' in n:
        a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups()); print((a+c)//2,(b+d)//2); break
P
); echo "TOCCO $1 -> $P"; [ -n "$P" ] && adb shell input tap $P; sleep 1; }
scrivi(){ adb shell input tap $CX $CY; sleep 0.4; adb shell input text "$(echo "$1" | sed 's/ /%s/g')"; adb shell input keyevent 66; sleep 0.6; }
t2(){ t 'Scrivi: parete 4,20 per 2,70' >/dev/null 2>&1; set -- $P; [ -n "$2" ] && CX=$1 && CY=$2; }
adb shell am start -W -n $A/.MainActivity; s 01-vuota 3
Z=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); 
CX=540; CY=1614; t2; scrivi "piano primo"; t2; scrivi "stanza camera matrimoniale"; for c in "parete 4,20 per 2,70" "finestra 1,20 per 1,40" "pareti in cotto 3,00 2,00 4,00 altezza 2,70" "soffitto 4 per 3" "paraspigoli 2,70 2,70 stop"; do t2; scrivi "$c"; done; s 02-tastiera; adb shell input keyevent 4; s 03-misure
t Schizzo; sleep 1; t "Got it"; adb shell input swipe 200 700 850 900 400; t Matita; s 04-strumenti; t Matita; t Fatto; s 05-dopo 2
t Altro; t "Nuovo rilievo"; t "Cancella e ricomincia"; s 06-nuovo 4; t "Più tardi"; s 07-domanda 12
adb logcat -d | grep -E "FATAL|E AndroidRuntime" | head -40 > foto/log.txt; cat foto/log.txt
adb shell pidof $A && echo "APP VIVA"
