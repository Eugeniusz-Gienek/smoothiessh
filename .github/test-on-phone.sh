#!/bin/bash
# Runs the tests on the phone that's connected and brings back the pictures they take
set -u
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
app=io.github.eugeniusz_gienek.smoothiessh
# Right after the start, the phone sometimes isn't ready for that yet
install() {
    for try in 1 2 3 4 5 6; do adb install -r "$1" && return; sleep 10; done
    exit 1
}
# The tests first: they pretend to be JuiceSSH, which is there before SmoothieSSH, too
install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
install app/build/outputs/apk/debug/app-debug.apk
adb logcat -G 16M; adb logcat -c
mkdir -p pictures
# Only some of them, to get somewhere faster on a branch
only=(); [ -f .github/only ] && only=(-e class "$(cat .github/only)")
adb shell am instrument -w -r -e timeout_msec 420000 "${only[@]}" $app.test/androidx.test.runner.AndroidJUnitRunner | tee tests.txt
adb pull /sdcard/Android/data/$app/files/pictures/. pictures/ || true
adb logcat -d -v time SmoothieSSH:V SmoothieSSHTest:V AndroidRuntime:E '*:S' > pictures/log.txt || true
grep 'MB/s' pictures/log.txt
if [ ${#only[@]} -gt 0 ]; then
    echo "::group::Pictures"
    for picture in pictures/*.webp; do echo "PICTURE $(basename "$picture") $(base64 -w0 "$picture")"; done
    echo "::endgroup::"
    echo "::group::Log"; tail -n 4000 pictures/log.txt; echo "::endgroup::"
    grep -q '^OK (' tests.txt; exit
fi
# The backup the tests have made. The original age has to be able to open it, with the password from there
mkdir -p backup && adb pull "$(adb shell 'ls /sdcard/Download/smoothiessh-*.age' | head -n 1 | tr -d '\r')" backup/backup.age
python3 .github/open-backup.py backup/backup.age 'correct horse 7' > backup/backup.json
if ! python3 -c 'import json; b = json.load(open("backup/backup.json")); assert sorted(h["name"] for h in b["hosts"]) == ["Router", "Zażółć box"] and "OPENSSH PRIVATE KEY" in b["keys"][0]["private"], b.keys()'; then
    echo "::error::age can't open the backup"; opened=1
else
    echo "age opens the backup"; opened=0
fi
(.github/release-on-phone.sh); release=$?
if [ "${GITHUB_REF_NAME:-main}" != main ]; then
    echo "::group::Pictures"
    for picture in pictures/*.webp; do echo "PICTURE $(basename "$picture") $(base64 -w0 "$picture")"; done
    echo "::endgroup::"
fi
if ! grep -q '^OK (' tests.txt; then
    echo "::group::Log"; tail -n 300 pictures/log.txt; echo "::endgroup::"
    echo "::group::Server"; sudo tail -n 50 /tmp/sshd.log; echo "::endgroup::"
    exit 1
fi
exit $((release + opened))
