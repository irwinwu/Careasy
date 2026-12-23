#!/bin/sh
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
if [ -z "${WINCE_TOOLCHAIN:-}" ]; then
    printf '%s\n' 'Set WINCE_TOOLCHAIN or source the toolchain share/wince-toolchain/env.sh first.' >&2
    exit 1
fi

cd "$SCRIPT_DIR"
make -f Makefile.llvm clean
make -f Makefile.llvm all

for artifact in build/Careasy.exe build/adb_driver.dll; do
    if [ ! -f "$artifact" ]; then
        printf 'Missing required artifact: %s\n' "$artifact" >&2
        exit 1
    fi
done

printf '%s\n' 'Package artifacts:'
ls -lh build/Careasy.exe build/adb_driver.dll
