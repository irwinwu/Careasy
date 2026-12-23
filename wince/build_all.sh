#!/bin/bash
set -euo pipefail

PROJECT_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
export PATH=/opt/mingw32ce/bin:/usr/bin:/bin
cd "$PROJECT_ROOT"

make -f Makefile.cegcc clean
make -f Makefile.cegcc all

for artifact in build/Careasy.exe build/adb_driver.dll; do
  if [ ! -f "$artifact" ]; then
    echo "Missing required package artifact: $artifact" >&2
    exit 1
  fi
done

echo "Package artifacts:"
ls -lh build/Careasy.exe build/adb_driver.dll

echo "--- build/Careasy.exe imports:"
arm-mingw32ce-objdump -p build/Careasy.exe | awk '/DLL Name:/{print "  DLL:",$3; f=1} f && NF==3 && $2 ~ /^[0-9]+$/ {n++} END{print "  funcs:",n}'
if arm-mingw32ce-objdump -p build/Careasy.exe | grep -E "_fpreset|waveOut|WSAStartup"; then
  echo "Forbidden import found in build/Careasy.exe" >&2
  exit 1
fi
