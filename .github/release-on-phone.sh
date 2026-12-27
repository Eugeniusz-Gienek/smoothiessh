#!/bin/bash
# The release build, without what isn't needed any more: is everything still there? Used from outside, as a person would
set -u
app=io.github.eugeniusz_gienek.smoothiessh
mkdir -p pictures
screen() { adb shell uiautomator dump /sdcard/window.xml > /dev/null 2>&1; adb shell cat /sdcard/window.xml; }
picture() { adb exec-out screencap -p > "/tmp/$1.png"; python3 -c "from PIL import Image; Image.open('/tmp/$1.png').convert('RGB').save('pictures/$1.webp', quality=70)"; }
# Waits for something with this text and taps in the middle of it. If there are several, the one at the top
tap() {
    for try in $(seq 1 20); do
        IFS=, read -r left top right bottom _ <<< "$(screen | grep -o "\(text\|content-desc\)=\"$1\"[^>]*" | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1,\2,\3,\4,/' | sort -t, -k2n | head -n 1)"
        if [ -n "${bottom:-}" ]; then adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2)); sleep 1; return; fi
        sleep 1
    done
    echo "::error::Not on the screen: $1"; picture release-failed; adb logcat -d -v time SmoothieSSH:V AndroidRuntime:E '*:S' | tail -n 60
    exit 1
}
adb uninstall $app > /dev/null 2>&1
adb install app/build/outputs/apk/release/app-release.apk || exit 1
adb shell pm grant $app android.permission.POST_NOTIFICATIONS
adb logcat -c
adb shell am start -W -n $app/.MainActivity
tap "Add a server"
tap "Address"
adb shell input text "tester@10.0.2.2:2222"
adb shell input keyevent KEYCODE_BACK
tap "Save and connect"
tap "Yes, connect"
tap "Password of tester"
adb shell input text "a%ssecret"
tap "OK"
sleep 4
adb shell input text "echo%srelease%s\>%s~/release.txt"
adb shell input keyevent KEYCODE_ENTER
sleep 2
picture release-terminal
# Selecting. What it needs from the terminal is found by its type, and somebody could have thrown that away here. The menu
# can't be seen from outside, so it's only known where "Select" is
adb shell input swipe 300 700 300 700 900
sleep 1
adb shell input tap 457 910
tap "All"
picture release-pen
tap "Copy"
tap "Fn"
tap "Fn"
tap "Files"
sleep 2
picture release-files
sudo cat /home/tester/release.txt
if [ "$(sudo cat /home/tester/release.txt)" != release ]; then echo "::error::The release build doesn't work"; exit 1; fi
# The editor
tap "Terminal"
adb shell input text "mkdir%srelease%s\&\&%scd%srelease%s\&\&%secho%sa%s=%s1%s\>%stest.conf"
adb shell input keyevent KEYCODE_ENTER
sleep 2
tap "Files"
tap "test.conf"
tap "Open in the editor"
tap "a = 1[^\"]*"
adb shell input text "b%s=%s2"
tap "Save"
sleep 2
picture release-editor
sudo cat /home/tester/release/test.conf
if [ "$(sudo cat /home/tester/release/test.conf)" != $'a = 1\nb = 2' ]; then echo "::error::The editor of the release build doesn't work"; exit 1; fi
tap "Back"
# And a big file: only the end of it comes to the phone
seq -f 'line %.0f' 1 500000 | sudo tee /home/tester/release/big.log > /dev/null; sudo chown tester: /home/tester/release/big.log
tap "More"
tap "Refresh"
tap "big.log"
tap "Open in the editor"
sleep 2
# The handle on the right, all the way down
IFS=, read -r left top right bottom _ <<< "$(screen | grep -o 'content-desc="Place in the file"[^>]*' | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1,\2,\3,\4,/' | head -n 1)"
adb shell input swipe $(((left + right) / 2)) $(((top + bottom) / 2)) $(((left + right) / 2)) 2390 1500
sleep 3
tap "[^\"]*line 500000[^\"]*"
adb shell input text "the%send"
tap "Save"
sleep 3
picture release-big
if [ "$(sudo tail -n 100 /home/tester/release/big.log | grep -c 'the end') $(sudo cat /home/tester/release/big.log | wc -l)" != "1 500000" ] || [ "$(sudo ls -A /home/tester/release | wc -l)" != 2 ]; then sudo ls -lA /home/tester/release; echo "::error::Big files don't work in the release build"; exit 1; fi
tap "Back"
# It breaks, and has to come back by itself
tap "Terminal"
sudo pkill -f 'sshd.*tester'
sleep 8
adb shell input text "echo%sagain%s\>%s~/release.txt"
adb shell input keyevent KEYCODE_ENTER
sleep 2
picture release-again
if [ "$(sudo cat /home/tester/release.txt)" != again ]; then echo "::error::The release build doesn't come back"; exit 1; fi
# The file manager as root
tap "Files"
tap "As root (sudo)"
tap "root . Kitchen\|root . 10.0.2.2"
picture release-sudo
# What isn't Kotlin: the programs of the phone's terminal, and Mosh
says() { # what the terminal has to say, after a command with spaces as %s
    adb shell input text "$1"; adb shell input keyevent KEYCODE_ENTER; sleep 2
    screen | grep -q "$2" || { echo "::error::The terminal doesn't say $2"; picture release-failed; adb logcat -d -v time SmoothieSSH:V AndroidRuntime:E '*:S' | tail -n 60; exit 1; }
}
adb shell am force-stop $app
adb shell am start -W -n $app/.MainActivity
tap "More"
tap "Terminal of this phone"
sleep 3
says "busybox%secho%sphone-\$\(\(6*7\)\)" phone-42
picture release-phone
adb shell am force-stop $app
adb shell am start -W -n $app/.MainActivity
tap "Add a server"
tap "Mosh"
tap "Address"
adb shell input text "tester@10.0.2.2:2224"
adb shell input keyevent KEYCODE_BACK
tap "Save and connect"
tap "Yes, connect"
tap "Password of tester"
adb shell input text "a%ssecret"
tap "OK"
sleep 6
says "ps%s-o%scomm=%s-p%s\\\$PPID" mosh-server
picture release-mosh
# The part that speaks with another app: JuiceSSH, or who pretends to be it, is still there from the tests
adb shell am force-stop $app
for what in READ_CONNECTIONS READ_CONNECTION_GROUPS OPEN_SESSIONS; do adb shell pm grant $app com.sonelli.juicessh.api.v1.permission.$what; done
adb shell am start -W -n $app/.MainActivity
tap "More"
tap "Bring servers over from JuiceSSH"
tap "Select none"
tap "Cinema"
tap "Import 1 server"
tap "With a key of its own"
tap "Add the key to 1 server"
tap "Works. SmoothieSSH can log in now"
picture release-key
# And the other way round: another app comes in here
for what in READ_CONNECTIONS OPEN_SESSIONS; do adb shell pm grant $app.test $app.api.v1.permission.$what; done
adb shell am start -W -n $app.test/$app.Visitor
tap "Log in"
tap "Let it in"
tap "Password of tester"
adb shell input text "a%ssecret"
tap "OK"
tap "Ended with 3"
picture release-visitor
# A backup, and the original age has to be able to open it
adb shell 'rm -f /sdcard/Download/smoothiessh-*'
adb shell am force-stop $app
adb shell am start -W -n $app/.MainActivity
tap "More"
tap "Settings"
# However long that page is by now
for i in $(seq 1 20); do screen | grep -q 'text="Make a backup"' && break; adb shell input swipe 500 1500 500 700 400; sleep 1; done
tap "Make a backup"
tap "Password for the backup"
adb shell input text "release%swords%s7"
tap "Once more"
adb shell input text "release%swords%s7"
adb shell input keyevent KEYCODE_BACK
tap "Save the backup"
tap "[Ss][Aa][Vv][Ee]"
tap "OK"
mkdir -p backup && adb pull "$(adb shell 'ls /sdcard/Download/smoothiessh-*' | head -n 1 | tr -d '\r')" backup/release.age
if ! python3 .github/open-backup.py backup/release.age 'release words 7' | grep -q '"address": "10.0.2.2"'; then echo "::error::age can't open the backup of the release build"; exit 1; fi
echo "age opens the backup of the release build"
adb logcat -d -v time AndroidRuntime:E '*:S' | grep -q FATAL && exit 1
adb shell am force-stop $app
adb uninstall $app > /dev/null
echo "The release build works"
