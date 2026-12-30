#!/bin/sh
# Downloads the official TorrServer builds and checks they are the ones this app was made with.
set -e
V=MatriX.153
get() {
  mkdir -p "app/src/main/jniLibs/$2"
  f="app/src/main/jniLibs/$2/libtorrserver.so"
  curl -sSfL -o "$f" "https://github.com/YouROK/TorrServer/releases/download/$V/TorrServer-android-$1"
  echo "$3  $f" | sha256sum -c -
}
cd "$(dirname "$0")"
get arm7 armeabi-v7a 15f139fe95666f758db074c5672451028736192e9b69691ea0450164ac149c45
get arm64 arm64-v8a bf16346dc735770e4c8e6e4c25b3e46732a20f203c186bd0a008f243ecde81b5
