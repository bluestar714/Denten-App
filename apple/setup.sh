#!/bin/sh
# 共通部分(DentenCore)を作る。core を変えたときに実行する。
set -eu
cd "$(dirname "$0")/.."
mkdir -p personal
./gradlew :core:assembleDentenCoreReleaseXCFramework
