#!/bin/bash
# Everything in the app that isn't Kotlin: what starts programs in a terminal, and the programs for the terminal of the
# phone itself (BusyBox, nano) and for Mosh. And the native part of the terminal, for as long as termlib.patch isn't in
# the library itself.
#
# Needs the Android NDK (ANDROID_NDK_HOME, or the newest one in ANDROID_HOME), a compiler for this computer, tic, make,
# cmake, patch, curl, unzip, xz and bzip2. The results go to app/src/main/jniLibs and app/src/main/assets/terminal, the sources of
# what isn't ours to native/build/sources.
#
# Android only runs programs that came with the app, from the folder with its libraries, and only takes files with names
# like libnano.so into that one. So that's what they're called.
set -euo pipefail
cd "$(dirname "$0")"
here=$PWD
work=$here/build
out=$here/../app/src/main/jniLibs
assets=$here/../app/src/main/assets/terminal
sources=$work/sources
api=26
# Where the app keeps what these programs need, see Phone.kt
prefix=/data/data/io.github.eugeniusz_gienek.smoothiessh/files/usr

busybox=1.38.0
nano=9.4
# Version 6.5 of 2025-08-30
ncurses=5f58399b2de47ed14bdfe3a0cb149293b27893d5
mosh=android-2026.11.12
# The same as in gradle/libs.versions.toml, app/build.gradle.kts looks after that
termlib=0.6.0

mkdir -p "$sources"
fetch() { # name, sha256, addresses
    local name=$1 sum=$2; shift 2
    if ! echo "$sum  $sources/$name" | sha256sum -c --status 2> /dev/null; then
        for address in "$@"; do
            curl -fsSL --retry 3 --connect-timeout 20 -o "$sources/$name" "$address" && break
        done
        echo "$sum  $sources/$name" | sha256sum -c || { sha256sum "$sources/$name"; exit 1; }
    fi
}
fetch "busybox-$busybox.tar.bz2" 34f9ea6ff8636f2c9241153b9114eefa9e65674a45318ae1ef95bb5f31c53bb2 \
    "https://busybox.net/downloads/busybox-$busybox.tar.bz2" "https://distfiles.gentoo.org/distfiles/busybox-$busybox.tar.bz2"
fetch "nano-$nano.tar.xz" f3b688f50d7458cd6cfcea1200a8dad7405fe92da7036200eb7ecf42480c99be \
    "https://www.nano-editor.org/dist/v${nano%%.*}/nano-$nano.tar.xz" "https://ftp.gnu.org/gnu/nano/nano-$nano.tar.xz"
fetch "ncurses-$ncurses.tar.gz" 28cd102efe6a2610e830cc79cf270da6ff0427b2022900a9a36d2761522f9576 \
    "https://github.com/ThomasDickey/ncurses-snapshots/archive/$ncurses.tar.gz"
fetch "termlib-$termlib.tar.gz" 49af1b1262a0c0b99788f6e57f24a176f2c9c120eb9e6bade458b9fbff1c4e0b \
    "https://github.com/connectbot/termlib/archive/refs/tags/$termlib.tar.gz"
[ -f "$sources/mosh4android-$mosh.tar.gz" ] ||
    curl -fsSL --retry 3 -o "$sources/mosh4android-$mosh.tar.gz" "https://github.com/connectbot/mosh4android/archive/refs/tags/$mosh.tar.gz"

ndk=${ANDROID_NDK_HOME:-$(find "$ANDROID_HOME/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)}
tools=$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin
echo "NDK: $(grep Revision "$ndk/source.properties")"
export AR=$tools/llvm-ar RANLIB=$tools/llvm-ranlib STRIP=$tools/llvm-strip NM=$tools/llvm-nm
# With :? the shell stops if one of them should ever be empty
rm -rf "${out:?}" "${assets:?}"
mkdir -p "$assets"

unpack() { # archive, folder
    rm -rf "${2:?}"
    mkdir -p "$2"
    tar -xf "$sources/$1" -C "$2" --strip-components=1
}
quietly() { # the whole of it only if it goes wrong
    "$@" > "$work/log.txt" 2>&1 || { tail -n 80 "$work/log.txt"; echo "Failed: $*"; exit 1; }
}

# What the terminals are drawn from. With the patch, a program with the whole screen for itself (nano, say) doesn't leave
# its lines in the shell when the phone is turned, and the prompt is where it belongs after it
unpack "termlib-$termlib.tar.gz" "$work/termlib"
patch -d "$work/termlib" -p1 < termlib.patch

for one in arm64-v8a:aarch64-linux-android armeabi-v7a:armv7a-linux-androideabi x86:i686-linux-android x86_64:x86_64-linux-android; do
    abi=${one%%:*}; target=${one##*:}; host=${target/armv7a/arm}
    export CC="$tools/$target$api-clang"
    # Newer phones have bigger pages of memory
    pages="-Wl,-z,max-page-size=16384"
    flags="-O2 -fPIE -fstack-protector-strong -D_FORTIFY_SOURCE=2"
    build=$work/$abi; mkdir -p "$out/$abi" "$build"
    echo "== $abi"

    "$CC" -shared -fPIC -O2 -Wall -Wextra -Werror -Wno-unused-parameter $pages -o "$out/$abi/libpty.so" pty.c

    # As the library builds it
    rm -rf "${build:?}/termlib"
    quietly cmake -S "$work/termlib/lib/src/main/cpp" -B "$build/termlib" -DCMAKE_BUILD_TYPE=RelWithDebInfo -DANDROID_ABI="$abi" \
        -DANDROID_PLATFORM="android-$api" -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake"
    quietly cmake --build "$build/termlib" -j "$(nproc)"
    "$STRIP" --strip-unneeded -o "$out/$abi/libjni_cb_term.so" "$build/termlib/libjni_cb_term.so"

    unpack "busybox-$busybox.tar.bz2" "$build/busybox"
    (
        cd "$build/busybox"
        # Android has it since 7, and two of them are one too many
        sed -i 's/^# undef HAVE_STRCHRNUL$/\/\/ &/' include/platform.h
        # So that scripts can be started like everywhere else, see script.c
        sed -i -e "/^#include \"busybox.h\"/r $here/script.c" \
            -e 's/errno == ENOEXEC) {$/(errno == ENOEXEC || ((errno == EACCES || errno == ENOENT) \&\& is_shell_script(cmd)))) {/' shell/ash.c
        [ "$(grep -c 'is_shell_script(' shell/ash.c)" = 2 ] || { echo "The shell isn't what it was"; exit 1; }
        quietly make allnoconfig
        while read -r name; do
            case $name in '#'* | '') continue ;; *=*) value=${name#*=} name=${name%%=*} ;; *) value=y ;; esac
            sed -i "/^# CONFIG_$name is not set\$/d;/^CONFIG_$name=/d" .config
            echo "CONFIG_$name=$value" >> .config
        done < "$here/busybox.config"
        sed -i -e '/^CONFIG_EXTRA_\(CFLAGS\|LDFLAGS\)=/d' .config
        # Clang would throw away what BusyBox does with its "constants"
        echo "CONFIG_EXTRA_CFLAGS=\"$flags -DBB_GLOBAL_CONST= -Wno-unknown-warning-option -Wno-ignored-optimization-argument\"" >> .config
        echo "CONFIG_EXTRA_LDFLAGS=\"-pie $pages\"" >> .config
        (yes '' 2> /dev/null || true) | make oldconfig > "$work/log.txt" 2>&1 || true
        # What somebody asked for and doesn't get
        while read -r name; do
            case $name in '#'* | '') continue ;; *=*) ;; *) name=$name=y ;; esac
            grep -qxF "CONFIG_$name" .config || echo "   not in it: $name"
        done < "$here/busybox.config"
        quietly make -j"$(nproc)" CC="$CC" AR="$AR" NM="$NM" STRIP="$STRIP" SKIP_STRIP=y busybox
        "$STRIP" -o "$out/$abi/libbusybox.so" busybox
    )

    unpack "ncurses-$ncurses.tar.gz" "$build/ncurses"
    (
        cd "$build/ncurses"
        export CFLAGS="$flags -DHAVE_TSEARCH=0"
        quietly ./configure --host="$host" --prefix="$build/libs" --with-build-cc=gcc --without-shared --with-normal --without-debug \
            --without-ada --without-cxx --without-cxx-binding --without-manpages --without-progs --without-tests --disable-stripping \
            --enable-widec --enable-overwrite --with-default-terminfo-dir="$prefix/share/terminfo" --with-terminfo-dirs="$prefix/share/terminfo"
        quietly make -j"$(nproc)" libs
        quietly make install.libs install.includes
    )

    unpack "nano-$nano.tar.xz" "$build/nano"
    (
        cd "$build/nano"
        export CFLAGS="$flags" CPPFLAGS="-I$build/libs/include" LDFLAGS="-pie $pages -L$build/libs/lib"
        export NCURSESW_CFLAGS="-I$build/libs/include" NCURSESW_LIBS="-L$build/libs/lib -lncursesw" LIBS=-lncursesw
        # Android has no glob before 9, nano brings one along
        quietly ./configure --host="$host" --prefix="$prefix" --sysconfdir="$prefix/etc" --enable-utf8 --disable-nls --disable-libmagic \
            ac_cv_header_glob_h=no ac_cv_header_pwd_h=no gl_cv_func_strcasecmp_works=yes
        quietly make -j"$(nproc)"
        "$STRIP" -o "$out/$abi/libnano.so" src/nano
    )
done

# The colours for nano
mkdir -p "$assets/share/nano"
cp "$work"/x86_64/nano/syntax/*.nanorc "$assets/share/nano/"
# Who has made all that, and what they allow
mkdir -p "$assets/share/licences"
cp "$work/x86_64/busybox/LICENSE" "$assets/share/licences/BusyBox"
cp "$work/x86_64/nano/COPYING" "$assets/share/licences/nano"
cp "$work/x86_64/ncurses/COPYING" "$assets/share/licences/ncurses"
tar -xOf "$sources/mosh4android-$mosh.tar.gz" "mosh4android-$mosh/COPYING" > "$assets/share/licences/Mosh"
# What the terminals can do
mkdir -p "$assets/share/terminfo"
tic -x -o "$assets/share/terminfo" -e xterm-256color,xterm,xterm-color,linux,vt100,screen,screen-256color,tmux,tmux-256color \
    "$work/x86_64/ncurses/misc/terminfo.src"

# Mosh, as ConnectBot builds it: https://github.com/connectbot/mosh4android
mkdir -p "$work/mosh"
while read -r sum abi; do
    name=mosh-android-$abi.zip
    [ -f "$work/mosh/$name" ] || curl -fsSL --retry 3 -o "$work/mosh/$name" "https://github.com/connectbot/mosh4android/releases/download/$mosh/$name"
    echo "$sum  $work/mosh/$name" | sha256sum -c
    unzip -p "$work/mosh/$name" mosh-client > "$out/$abi/libmosh-client.so"
done < "$here/mosh.sha256"

cp "$here/build.sh" "$here/busybox.config" "$here/script.c" "$here/mosh.sha256" "$here/termlib.patch" "$sources/"
find "$out" -type f -name '*.so' | sort | xargs ls -l
du -sh "$assets" "$sources"
