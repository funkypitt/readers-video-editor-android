#!/usr/bin/env bash
# Builds bench/phone_whisper from the speech module's vendored whisper.cpp, with the flags of its
# x86_64 build (speech/src/main/cpp/CMakeLists.txt): the same sources, GGML_USE_LLAMAFILE, -O3.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
W=$here/../speech/src/main/cpp/whisper.cpp
out=$here/.build
mkdir -p "$out/gen"
sed 's/@GGML_VERSION@/0.9.7/; s/@GGML_BUILD_COMMIT@/vendored/' "$W/ggml/src/ggml-version.h.in" > "$out/gen/ggml-version.h"
SRC=(
  ggml/src/ggml.c ggml/src/ggml.cpp ggml/src/ggml-alloc.c ggml/src/ggml-backend.cpp
  ggml/src/ggml-backend-meta.cpp ggml/src/ggml-opt.cpp ggml/src/ggml-threading.cpp
  ggml/src/ggml-quants.c ggml/src/gguf.cpp ggml/src/ggml-backend-dl.cpp ggml/src/ggml-backend-reg.cpp
  ggml/src/ggml-cpu/ggml-cpu.c ggml/src/ggml-cpu/ggml-cpu.cpp ggml/src/ggml-cpu/repack.cpp
  ggml/src/ggml-cpu/iqp.cpp ggml/src/ggml-cpu/hbm.cpp ggml/src/ggml-cpu/quants.c ggml/src/ggml-cpu/traits.cpp
  ggml/src/ggml-cpu/amx/amx.cpp ggml/src/ggml-cpu/amx/mmq.cpp
  ggml/src/ggml-cpu/binary-ops.cpp ggml/src/ggml-cpu/unary-ops.cpp ggml/src/ggml-cpu/vec.cpp ggml/src/ggml-cpu/ops.cpp
  ggml/src/ggml-cpu/llamafile/sgemm.cpp
  ggml/src/ggml-cpu/arch/x86/quants.c ggml/src/ggml-cpu/arch/x86/repack.cpp
  src/whisper.cpp
)
INC=(-I"$out/gen" -I"$W/include" -I"$W/src" -I"$W/ggml/include" -I"$W/ggml/src" -I"$W/ggml/src/ggml-cpu")
DEF=(-DGGML_USE_CPU -DGGML_USE_LLAMAFILE -D_GNU_SOURCE -DWHISPER_VERSION=\"1.9.4\")
FLAGS=(-O3 -mavx2 -mfma -mf16c -msse4.2 -fPIC -w)
objs=()
for s in "${SRC[@]}" ; do
  o="$out/$(echo "$s" | tr '/' '_').o"
  objs+=("$o")
  [ "$o" -nt "$W/$s" ] && continue
  case "$s" in
    *.c) gcc -std=c11 "${FLAGS[@]}" "${DEF[@]}" "${INC[@]}" -c "$W/$s" -o "$o" & ;;
    *)   g++ -std=c++17 "${FLAGS[@]}" "${DEF[@]}" "${INC[@]}" -c "$W/$s" -o "$o" & ;;
  esac
done
wait
gcc -std=c11 "${FLAGS[@]}" "${DEF[@]}" "${INC[@]}" -c "$here/phone_whisper.c" -o "$out/phone_whisper.o"
g++ "$out/phone_whisper.o" "${objs[@]}" -o "$here/.build/phone_whisper" -lpthread -lm -fopenmp
echo "built $here/.build/phone_whisper"
