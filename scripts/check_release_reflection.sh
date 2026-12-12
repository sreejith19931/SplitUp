#!/usr/bin/env bash
# Android creates view models, workers, services, receivers and activities by
# reflection, with a fixed constructor. If R8 removes that constructor, the app
# crashes on start (FinanceViewModel did this in 1.7.1: no (Application)
# constructor survived, so the app died before the first screen).
#
# This script reads the release APK's own method list and fails when any of
# those constructors is missing.
#
# Usage:
#   scripts/check_release_reflection.sh [path/to/app-release.apk]
#
# With no argument it takes the newest APK in app/build/outputs/apk/release.

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if [ "${1:-}" != "" ]; then
  APK="$1"
else
  APK="$(ls -t app/build/outputs/apk/release/*.apk 2>/dev/null | head -1 || true)"
fi

if [ -z "${APK:-}" ] || [ ! -f "$APK" ]; then
  echo "FAIL: no release APK found." >&2
  echo "Build one first: ./gradlew assembleRelease" >&2
  exit 2
fi

find_dexdump() {
  if command -v dexdump >/dev/null 2>&1; then
    command -v dexdump
    return 0
  fi
  local root found
  for root in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk" "${LOCALAPPDATA:-}/Android/Sdk"; do
    [ -n "$root" ] || continue
    if [ -d "$root/build-tools" ]; then
      found="$(ls -d "$root"/build-tools/*/dexdump* 2>/dev/null | sort -V | tail -1 || true)"
      if [ -n "$found" ]; then
        echo "$found"
        return 0
      fi
    fi
  done
  return 1
}

DEXDUMP="$(find_dexdump || true)"
if [ -z "$DEXDUMP" ]; then
  echo "FAIL: dexdump not found." >&2
  echo "Install Android SDK build-tools, or set ANDROID_HOME." >&2
  exit 2
fi

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

if ! unzip -o -q "$APK" "classes*.dex" -d "$TMP"; then
  echo "FAIL: could not read classes.dex from $APK" >&2
  exit 2
fi

DUMP="$TMP/dump.txt"
: > "$DUMP"
for dex in "$TMP"/classes*.dex; do
  "$DEXDUMP" "$dex" >> "$DUMP" 2>/dev/null || true
done

if [ ! -s "$DUMP" ]; then
  echo "FAIL: dexdump produced no output for $APK" >&2
  exit 2
fi

# Prints the dexdump block for one class descriptor (e.g. Lcom/x/Y;).
class_block() {
  awk -v d="$1" '
    /Class descriptor/ {
      gsub(/\r/, "")
      cur = $NF
      gsub(/[^A-Za-z0-9_\/;$]/, "", cur)
      if (cur == d) { inside = 1; next } else { inside = 0 }
    }
    inside && /^  Class #[0-9]+/ { exit }
    inside { print }
  ' "$DUMP"
}

has_class() {
  [ -n "$(class_block "$1")" ]
}

# $1 = class descriptor, $2 = exact method type, e.g. (Landroid/app/Application;)V
has_constructor() {
  class_block "$1" | grep -A1 "name          : '<init>'" | grep -qF "type          : '$2'"
}

FAILED=0
CHECKED=0

check() {
  local label="$1" desc="$2" sig="$3" fix="$4"
  CHECKED=$((CHECKED + 1))
  if ! has_class "$desc"; then
    echo "FAIL  $label"
    echo "      The class itself is missing from the release APK."
    echo "      $fix"
    FAILED=$((FAILED + 1))
    return
  fi
  if has_constructor "$desc" "$sig"; then
    echo "ok    $label"
  else
    echo "FAIL  $label"
    echo "      Android creates this class with the constructor $sig"
    echo "      but the release APK does not have it."
    echo "      $fix"
    FAILED=$((FAILED + 1))
  fi
}

VM_FIX="Mark the constructor @JvmOverloads, or give it that exact parameter list, and keep the rule in app/src/main/keepRules/rules.keep."
WORKER_FIX="Keep the (Context, WorkerParameters) constructor; see app/src/main/keepRules/rules.keep."
PLAIN_FIX="Give the class a public no-argument constructor; see app/src/main/keepRules/rules.keep."

check "FinanceViewModel (Application)" \
  "Lcom/finance/splitup/viewmodel/FinanceViewModel;" \
  "(Landroid/app/Application;)V" "$VM_FIX"
check "AuthViewModel (Application)" \
  "Lcom/finance/splitup/viewmodel/AuthViewModel;" \
  "(Landroid/app/Application;)V" "$VM_FIX"

check "CloudSyncWorker (Context, WorkerParameters)" \
  "Lcom/finance/splitup/data/CloudSyncWorker;" \
  "(Landroid/content/Context;Landroidx/work/WorkerParameters;)V" "$WORKER_FIX"
check "RecurringExpenseWorker (Context, WorkerParameters)" \
  "Lcom/finance/splitup/data/RecurringExpenseWorker;" \
  "(Landroid/content/Context;Landroidx/work/WorkerParameters;)V" "$WORKER_FIX"
check "ApprovalActionWorker (Context, WorkerParameters)" \
  "Lcom/finance/splitup/data/ApprovalActionWorker;" \
  "(Landroid/content/Context;Landroidx/work/WorkerParameters;)V" "$WORKER_FIX"

check "MainActivity ()" \
  "Lcom/finance/splitup/MainActivity;" "()V" "$PLAIN_FIX"
check "SplitUpMessagingService ()" \
  "Lcom/finance/splitup/data/SplitUpMessagingService;" "()V" "$PLAIN_FIX"
check "PaymentNotificationListenerService ()" \
  "Lcom/finance/splitup/data/PaymentNotificationListenerService;" "()V" "$PLAIN_FIX"
check "NotificationActionReceiver ()" \
  "Lcom/finance/splitup/data/NotificationActionReceiver;" "()V" "$PLAIN_FIX"

echo
echo "Checked $CHECKED reflected constructors in $(basename "$APK")."
if [ "$FAILED" -gt 0 ]; then
  echo "FAIL: $FAILED of $CHECKED constructors are missing. The app will crash on start." >&2
  exit 1
fi
echo "All reflected constructors are present."
