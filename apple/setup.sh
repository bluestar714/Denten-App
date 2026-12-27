#!/bin/sh
# local.properties のトークンを Xcode 用に書き出し、共通部分(DentenCore)を作る。
# core を変えたときや、トークンを変えたときに実行する。
set -eu
cd "$(dirname "$0")/.."
umask 077
mkdir -p apple/Local personal
python3 - <<'P'
import json
d = dict(l.strip().split("=", 1) for l in open("local.properties") if "=" in l and not l.startswith("#"))
json.dump({"token": d.get("odpt.token", ""), "until": d.get("odpt.until", "")}, open("apple/Local/odpt.json", "w"))
P
umask 022
[ "${1:-}" = "--token-only" ] || ./gradlew :core:assembleDentenCoreReleaseXCFramework
