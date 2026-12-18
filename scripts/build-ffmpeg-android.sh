#!/usr/bin/env bash
set -euo pipefail

: "${ANDROID_HOME:?ANDROID_HOME is required}"
NDK_VERSION="${NDK_VERSION:-27.2.12479018}"
NDK="$ANDROID_HOME/ndk/$NDK_VERSION"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
API=24
ABI=arm64-v8a
ROOT="$PWD"
WORK="$ROOT/.native-build"
PREFIX="$WORK/prefix"

test -x "$TOOLCHAIN/bin/aarch64-linux-android${API}-clang"
mkdir -p "$WORK" "$PREFIX"

# Build the full official SVT-AV1 profile as a static Android library (preset 6 supported).
git clone --depth 1 --branch v4.3.1 https://github.com/AOMediaCodec/SVT-AV1.git "$WORK/SVT-AV1"
cmake -S "$WORK/SVT-AV1" -B "$WORK/svt-build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$API" \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DCMAKE_INSTALL_LIBDIR=lib -DCMAKE_INSTALL_INCLUDEDIR=include \
  -DBUILD_SHARED_LIBS=OFF -DBUILD_APPS=OFF -DBUILD_TESTING=OFF \
  -DMOBILE_BUILD=OFF -DCMAKE_POSITION_INDEPENDENT_CODE=ON
cmake --build "$WORK/svt-build" --parallel 2
cmake --install "$WORK/svt-build"

test -s "$PREFIX/lib/libSvtAv1Enc.a"
test -s "$PREFIX/lib/pkgconfig/SvtAv1Enc.pc"

# Cross-compile FFmpeg and link the official SVT-AV1 library into its binary.
git clone --depth 1 --branch n8.1 https://github.com/FFmpeg/FFmpeg.git "$WORK/FFmpeg"
export CC="$TOOLCHAIN/bin/aarch64-linux-android${API}-clang"
export CXX="$TOOLCHAIN/bin/aarch64-linux-android${API}-clang++"
export AR="$TOOLCHAIN/bin/llvm-ar"
export AS="$CC"
export NM="$TOOLCHAIN/bin/llvm-nm"
export RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
export STRIP="$TOOLCHAIN/bin/llvm-strip"
export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
export CFLAGS="-O3 -fPIC"
export CXXFLAGS="-O3 -fPIC"
pkg-config --atleast-version=0.9.0 SvtAv1Enc
pkg-config --cflags --libs --static SvtAv1Enc

cd "$WORK/FFmpeg"
./configure \
  --prefix="$PREFIX/ffmpeg" \
  --target-os=android --arch=aarch64 --cpu=armv8-a \
  --enable-cross-compile --sysroot="$TOOLCHAIN/sysroot" \
  --cc="$CC" --cxx="$CXX" --ar="$AR" --as="$AS" \
  --nm="$NM" --ranlib="$RANLIB" --strip="$STRIP" \
  --pkg-config=pkg-config --pkg-config-flags=--static \
  --enable-static --disable-shared --enable-pic \
  --enable-libsvtav1 --disable-doc --disable-debug \
  --disable-ffplay --disable-ffprobe \
  --extra-cflags="-I$PREFIX/include" \
  --extra-ldflags="-L$PREFIX/lib -Wl,-z,max-page-size=16384" \
  --extra-libs="-lc++_static -lm -ldl -llog"

grep -q '^#define CONFIG_LIBSVTAV1_ENCODER 1' config_components.h
make -j2
make install

FFMPEG="$PREFIX/ffmpeg/bin/ffmpeg"
test -s "$FFMPEG"
file "$FFMPEG"
mkdir -p "$ROOT/app/src/main/jniLibs/$ABI"
cp "$FFMPEG" "$ROOT/app/src/main/jniLibs/$ABI/libffmpeg.so"
chmod 755 "$ROOT/app/src/main/jniLibs/$ABI/libffmpeg.so"
echo "Bundled Android FFmpeg with SVT-AV1 in JNI libs: $ROOT/app/src/main/jniLibs/$ABI/libffmpeg.so"
