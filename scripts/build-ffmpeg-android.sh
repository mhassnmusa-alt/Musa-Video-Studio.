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

# Build FreeType, FriBidi, HarfBuzz and libass so FFmpeg can burn styled ASS/SRT
# subtitles and discover user-imported fonts from the app's private fonts directory.
git clone --depth 1 --branch VER-2-13-3 https://gitlab.freedesktop.org/freetype/freetype.git "$WORK/freetype"
cmake -S "$WORK/freetype" -B "$WORK/freetype-build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$API" \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DBUILD_SHARED_LIBS=OFF -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
  -DFT_DISABLE_ZLIB=TRUE -DFT_DISABLE_BZIP2=TRUE -DFT_DISABLE_PNG=TRUE
cmake --build "$WORK/freetype-build" --parallel 2
cmake --install "$WORK/freetype-build"

export CC="$TOOLCHAIN/bin/aarch64-linux-android${API}-clang"
export CXX="$TOOLCHAIN/bin/aarch64-linux-android${API}-clang++"
export AR="$TOOLCHAIN/bin/llvm-ar"
export RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"

git clone --depth 1 --branch v1.0.16 https://github.com/fribidi/fribidi.git "$WORK/fribidi"
cd "$WORK/fribidi"
autoreconf -fi
./configure --host=aarch64-linux-android --prefix="$PREFIX" --disable-shared --enable-static
make -j2
make install

git clone --depth 1 --branch 10.2.0 https://github.com/harfbuzz/harfbuzz.git "$WORK/harfbuzz"
cmake -S "$WORK/harfbuzz" -B "$WORK/harfbuzz-build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$API" \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DCMAKE_PREFIX_PATH="$PREFIX" -DBUILD_SHARED_LIBS=OFF \
  -DHB_BUILD_UTILS=OFF -DHB_BUILD_SUBSET=OFF -DHB_HAVE_FREETYPE=ON \
  -DHB_HAVE_GLIB=OFF -DHB_HAVE_ICU=OFF -DHB_HAVE_GRAPHITE=OFF
cmake --build "$WORK/harfbuzz-build" --parallel 2
cmake --install "$WORK/harfbuzz-build"

git clone --depth 1 --branch 0.17.3 https://github.com/libass/libass.git "$WORK/libass"
cmake -S "$WORK/libass" -B "$WORK/libass-build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$API" \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DCMAKE_PREFIX_PATH="$PREFIX" -DBUILD_SHARED_LIBS=OFF \
  -DFONTCONFIG=OFF -DFREETYPE=ON -DFRIBIDI=ON -DHARFBUZZ=ON \
  -DREQUIRE_HARFBUZZ=ON -DREQUIRE_FRIBIDI=ON -DENABLE_TESTS=OFF
cmake --build "$WORK/libass-build" --parallel 2
cmake --install "$WORK/libass-build"

# Cross-compile FFmpeg and link SVT-AV1 plus libass into its binary.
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
  --enable-libsvtav1 --enable-libass --disable-doc --disable-debug \
  --disable-ffplay --disable-ffprobe \
  --extra-cflags="-I$PREFIX/include" \
  --extra-ldflags="-L$PREFIX/lib -Wl,-z,max-page-size=16384" \
  --extra-libs="-lc++_static -lm -ldl -llog"

grep -q '^#define CONFIG_LIBSVTAV1_ENCODER 1' config_components.h
grep -q '^#define CONFIG_ASS_FILTER 1' config_components.h
grep -q '^#define CONFIG_SUBTITLES_FILTER 1' config_components.h
make -j2
make install

FFMPEG="$PREFIX/ffmpeg/bin/ffmpeg"
test -s "$FFMPEG"
file "$FFMPEG"
mkdir -p "$ROOT/app/src/main/jniLibs/$ABI"
cp "$FFMPEG" "$ROOT/app/src/main/jniLibs/$ABI/libffmpeg.so"
chmod 755 "$ROOT/app/src/main/jniLibs/$ABI/libffmpeg.so"
echo "Bundled Android FFmpeg with SVT-AV1 in JNI libs: $ROOT/app/src/main/jniLibs/$ABI/libffmpeg.so"
