#!/bin/bash
# XcodeGen déjà compilé (Homebrew le recompile sur Mac Intel : 6 minutes)
set -e
d="${TMPDIR:-/tmp}/xcodegen-bin"
if [ ! -x "$d/xcodegen/bin/xcodegen" ]; then
  mkdir -p "$d"
  curl -sfL --retry 3 -o "$d/x.zip" https://github.com/yonaskolb/XcodeGen/releases/download/2.44.1/xcodegen.zip
  echo "a2e905fb68446e9bb4008cdfe2e13e3f176d0cbcca828b71770f8e53fca91b73  $d/x.zip" | shasum -a 256 -c -
  unzip -qo "$d/x.zip" -d "$d"
fi
"$d/xcodegen/bin/xcodegen" "$@"
