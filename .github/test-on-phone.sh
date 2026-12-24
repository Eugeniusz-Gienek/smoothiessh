#!/bin/bash
# Runs the tests on the phone that's connected and brings back the pictures they take
set -u
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
app=io.github.eugeniusz_gienek.smoothiessh
# The tests first: they pretend to be JuiceSSH, which is there before SmoothieSSH, too
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
adb logcat -G 16M; adb logcat -c
mkdir -p pictures
adb shell am instrument -w -r $app.test/androidx.test.runner.AndroidJUnitRunner | tee tests.txt
adb pull /sdcard/Android/data/$app/files/pictures/. pictures/ || true
adb logcat -d -v time SmoothieSSH:V SmoothieSSHTest:V AndroidRuntime:E '*:S' > pictures/log.txt || true
grep 'MB/s' pictures/log.txt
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
exit $release
