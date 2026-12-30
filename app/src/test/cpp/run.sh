#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
compiler=("${CC:-cc}")
if [ "${SANITIZE:-0}" = "1" ]; then
    compiler+=(-fsanitize=address,undefined -fno-omit-frame-pointer -fno-sanitize-recover=all)
fi
cpp=../../main/cpp
plist=$cpp/third_party/libplist
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp -R "$cpp/third_party/UxPlay/lib" "$tmp/"
for patchfile in uxplay-1.73.7-receiver-fixes iscreen-media iscreen-mirror iscreen-property iscreen-access; do
    patch -d "$tmp" -p1 --batch -s < "$cpp/patches/$patchfile.patch"
done
media_flags=(
    -D_GNU_SOURCE -DHAVE_STRNDUP -DPACKAGE_VERSION=\"2.6.0\"
    -I"$plist/include" -I"$plist/libcnary/include" -I"$plist/src" -I"$cpp" -I"$tmp/lib"
)
"${compiler[@]}" "${media_flags[@]}" \
    media_test.c "$tmp"/lib/http_request.c "$tmp"/lib/llhttp/*.c \
    "$plist"/src/*.c "$plist"/libcnary/node*.c -lm -o "$tmp/check"
"$tmp/check"
# Exercise the patched control path with deterministic socket/thread stand-ins.
sed -n '/^raop_rtp_mirror_init_aes(/,/^}/p; /^raop_rtp_mirror_start(/,/^}/p; /^void raop_rtp_mirror_stop(/,/^}/p' \
    "$tmp/lib/raop_rtp_mirror.c" | sed '/^raop_rtp_mirror_/s/^/void /' > "$tmp/setup.inc"
"${compiler[@]}" -I"$tmp" mirror_setup_test.c -o "$tmp/setup"
"$tmp/setup"
# Compile the production property handler with host request parsing and libplist.
sed -nE '/^(\*hls_get_current_video|http_handler_stop|http_handler_set_property)\(/,/^}/p' \
    "$tmp/lib/http_handlers.h" | sed -E '/^(\*hls_get_current_video|http_handler_)/{s/^/static void /;}' > "$tmp/property.inc"
"${compiler[@]}" "${media_flags[@]}" -I"$tmp" \
    property_test.c "$tmp"/lib/http_request.c "$tmp"/lib/llhttp/*.c \
    "$plist"/src/*.c "$plist"/libcnary/node*.c -lm -o "$tmp/property"
"$tmp/property"
