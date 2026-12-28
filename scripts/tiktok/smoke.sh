#!/usr/bin/env bash
# On an ephemeral GitHub-hosted Ubuntu runner: bash smoke.sh SIGNED.apk
# REQUIRE_BLUEIT=1 also fails if the settings activity is not exported.
set -euo pipefail
fail() { echo "SMOKE=FAIL $1" >&2; exit 1; }
[[ $# == 1 && -f $1 ]] || fail 'Expected one signed APK'
apk=$(realpath -- "$1")
pkg=com.zhiliaoapp.musically
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK required}}
export PATH="$sdk/cmdline-tools/latest/bin:$sdk/platform-tools:$sdk/emulator:$PATH"
bt=$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
[[ -x $bt/apksigner && -x $bt/aapt ]] || fail 'Android build tools unavailable'
"$bt/apksigner" verify "$apk" >/dev/null 2>&1 || fail 'APK signature invalid'
package=$("$bt/aapt" dump badging "$apk" 2>/dev/null | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
[[ $package == "$pkg" ]] || fail 'Expected global TikTok APK'
[[ -c /dev/kvm ]] || fail 'KVM device missing'
if [[ ! -w /dev/kvm && ${RUNNER_ENVIRONMENT:-} == github-hosted ]]; then
    sudo -n chgrp "$(id -gn)" /dev/kvm
    sudo -n chmod g+rw /dev/kvm
fi
[[ -r /dev/kvm && -w /dev/kvm ]] || fail 'KVM permission denied'

tmp=$(mktemp -d)
cleanup() {
    if [[ -n ${emu:-} ]]; then
        kill "$emu" 2>/dev/null || true
        wait "$emu" 2>/dev/null || true
    fi
    rm -rf -- "$tmp"
}
trap cleanup EXIT
trap 'exit 130' INT TERM
export ANDROID_AVD_HOME="$tmp/avd" ANDROID_EMULATOR_HOME="$tmp"
mkdir -p "$ANDROID_AVD_HOME"
image='system-images;android-30;google_apis;x86_64'
name="blueit_$$"
sdkmanager --sdk_root="$sdk" 'emulator' 'platform-tools' "$image" </dev/null >/dev/null
printf 'no\n' | avdmanager create avd -n "$name" -k "$image" -d pixel_2 >/dev/null
adb start-server
device() { timeout 30 adb -s emulator-5580 "$@"; }
if adb devices | grep -E '^emulator-5580[[:space:]]' >/dev/null; then fail 'AVD port in use'; fi
emulator -avd "$name" -port 5580 -accel on -gpu swiftshader -cores 2 -memory 3072 \
    -no-window -no-boot-anim -no-audio -no-snapshot -camera-front none -camera-back none \
    >"$tmp/emulator.log" 2>&1 &
emu=$!
deadline=$((SECONDS + 300))
until device emu avd name 2>/dev/null | tr -d '\r' | grep -Fx "$name" >/dev/null; do
    kill -0 "$emu" 2>/dev/null || fail 'AVD exited before identification'
    (( SECONDS < deadline )) || fail 'AVD identification timeout'
    sleep 3
done
until [[ $(device shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; do
    kill -0 "$emu" 2>/dev/null || fail 'AVD exited during boot'
    (( SECONDS < deadline )) || fail 'AVD boot timeout'
    sleep 3
done
device emu avd name | tr -d '\r' | grep -Fx "$name" >/dev/null || fail 'Unexpected AVD identity'
device shell getprop ro.product.cpu.abilist | tr -d '\r' | tr ',' '\n' | grep -Fx arm64-v8a >/dev/null || fail 'No ARM64 translation'
echo 'ARM64=PASS'
device shell input keyevent KEYCODE_WAKEUP
device shell wm dismiss-keyguard
timeout 240 adb -s emulator-5580 install "$apk" >/dev/null 2>&1 || fail 'APK installation failed'
echo 'INSTALL=PASS'

# Keep UI, activity and crash data in memory only. Do not print device logs or accept prompts.
python3 - "$pkg" <<'PY'
import os, re, subprocess, sys, time

pkg = sys.argv[1]
def fail(reason):
    sys.exit("SMOKE=FAIL " + reason)

def shell(*args, optional=False, tty=False):
    try:
        opts = ["-tt"] if tty else []
        p = subprocess.run(["adb", "-s", "emulator-5580", "shell", *opts, *args],
                           capture_output=True, timeout=45, text=True, errors="replace")
    except subprocess.TimeoutExpired:
        fail("ADB timeout")
    if p.returncode and not optional:
        fail("ADB failed: " + args[0])
    return p.stdout + p.stderr

def healthy():
    events = shell("logcat", "-b", "events", "-d", "-s", "am_crash:I", "am_anr:I")
    if pkg in events or pkg in shell("logcat", "-b", "crash", "-d"):
        fail("TikTok crash or ANR")
    pid = shell("pidof", pkg, optional=True).strip()
    if not pid.isdigit():
        fail("TikTok process missing")
    return pid

def focused():
    return any("mCurrentFocus=" in line and pkg + "/" in line
               for line in shell("dumpsys", "window").splitlines())

def ui():
    return shell("uiautomator", "dump", "/dev/tty", optional=True, tty=True)

def launch(*args):
    return shell("am", "start", "-W", *args, optional=True)

start = launch("-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-p", pkg)
if "Status: ok" not in start:
    fail("Launcher failed")
pid = healthy()
for _ in range(5):
    time.sleep(4)
    if healthy() != pid:
        fail("Unexpected restart")
if not focused():
    fail("TikTok has no focused window")
if f'package="{pkg}"' not in ui():
    # A continuously animating feed can prevent UIAutomator from reaching idle.
    frames = shell("dumpsys", "gfxinfo", pkg)
    if not re.search(r"Total frames rendered:\s*[1-9]", frames):
        fail("No TikTok UI or rendered frames")
print("START=PASS UI=PASS")

print("STOCK=PASS")
sys.exit(0)
component = pkg + "/com.bytedance.ies.ugc.aweme.commercialize.compliance.personalization.AdPersonalizationActivity"
result = launch("-n", component, "-a", "blueit_service_settings", "--ez", "blueit_service", "true")
if "Permission Denial" in result or "not exported" in result:
    print("BLUEIT=UNVERIFIED (activity inaccessible to shell)")
    if os.getenv("REQUIRE_BLUEIT") == "1":
        fail("BlueIT settings inaccessible")
elif "Status: ok" not in result:
    fail("BlueIT activity failed to start")
else:
    time.sleep(3)
    page = ui()
    if not focused() or f'package="{pkg}"' not in page or "BlueIT Service" not in page or "Feed filter" not in page:
        fail("BlueIT settings UI missing")
    print("BLUEIT=PASS")
if healthy() != pid:
    fail("Process changed during settings check")
print("CRASH_CHECK=PASS")
PY
