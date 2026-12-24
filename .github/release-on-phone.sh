#!/bin/bash
# The release build, without what isn't needed any more: is everything still there? Used from outside, as a person would
set -u
app=io.github.eugeniusz_gienek.smoothiessh
mkdir -p pictures
screen() { adb shell uiautomator dump /sdcard/window.xml > /dev/null 2>&1; adb shell cat /sdcard/window.xml; }
picture() { adb exec-out screencap -p > "/tmp/$1.png"; python3 -c "from PIL import Image; Image.open('/tmp/$1.png').convert('RGB').save('pictures/$1.webp', quality=70)"; }
# Waits for something with this text and taps in the middle of it
tap() {
    for try in $(seq 1 20); do
        IFS=, read -r left top right bottom _ <<< "$(screen | grep -o "\(text\|content-desc\)=\"$1\"[^>]*" | head -n 1 | grep -o '\[[0-9]*,[0-9]*\]' | tr -d '[]' | tr '\n' ',')"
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
tap "Files"
sleep 2
picture release-files
sudo cat /home/tester/release.txt
if [ "$(sudo cat /home/tester/release.txt)" != release ]; then echo "::error::The release build doesn't work"; exit 1; fi
adb logcat -d -v time AndroidRuntime:E '*:S' | grep -q FATAL && exit 1
adb shell am force-stop $app
adb uninstall $app > /dev/null
echo "The release build works"
