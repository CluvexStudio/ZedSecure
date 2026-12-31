#!/bin/sh
# Run with /bin/sh. No network changes, VPN binary or administrator access.
set -eu
. "$(dirname "$0")/../desktop/src/main/resources/dev/cluvex/zedsecure/desktop/core/mac-bypass.sh"

RUN=$(mktemp -d)
trap 'rm -rf "$RUN"' EXIT
CTRL="$RUN/ctrl"
mkdir "$CTRL"
host=203.0.113.25
first=192.0.2.1
second=192.0.2.254
gateway=$first
device=en0
ZP=123

netstat() {
    if [ -f "$RUN/empty" ]; then return 0; fi
    if [ -f "$RUN/error" ]; then return 1; fi
    echo 'Destination Gateway Flags Netif Expire'
    echo 'default 192.0.2.70 UGScIg en1'
    echo 'default 172.19.0.1 UGScg utun4'
    if [ -n "$gateway" ]; then echo "default $gateway UGScg $device"; fi
    echo '0/1 utun4 UScg utun4'
    echo '128.0/1 utun4 USc utun4'
    echo '198.51.100.4 192.0.2.78 UGHS en0'
    echo "$host 192.0.2.77 UGHSI en0"
    if [ -f "$RUN/route" ]; then cat "$RUN/route"; fi
}

route() {
    echo "$*" >> "$RUN/calls"
    if [ -f "$RUN/fail-once" ]; then rm "$RUN/fail-once"; return 1; fi
    case "$2" in
        add) echo "$4 $5 UGHS1 $device" > "$RUN/route" ;;
        delete) rm "$RUN/route" ;;
        *) return 1 ;;
    esac
}

expect() {
    actual=$(cat "$RUN/calls")
    if [ "$actual" != "$1" ]; then
        printf 'Expected [%s], got [%s]\n' "$1" "$actual" >&2
        exit 1
    fi
    : > "$RUN/calls"
}

printf '%s\n' "$host" "$host" 198.51.100.4 2001:db8::1 '1.2.3.4 -net' 300.1.2.3 > "$CTRL/bypass"
start_bypass
expect "-n add -host $host $first -proto1"
sync_bypass
gateway=
sync_bypass
expect ""

# Different Wi-Fi, same adapter. Retry a refused deletion on the next poll.
gateway=$second
touch "$RUN/fail-once"
for tick in 1 2 3 4 5 6 7; do poll_bypass; done
expect ""
if poll_bypass; then exit 1; fi
expect "-n delete -host $host $first"
sync_bypass
expect "-n delete -host $host $first
-n add -host $host $second -proto1"

# The interface can also change while the gateway address stays the same.
device=en1
sync_bypass
expect "-n delete -host $host $second
-n add -host $host $second -proto1"
rm "$RUN/route"
touch "$RUN/fail-once"
if sync_bypass; then exit 1; fi
expect "-n add -host $host $second -proto1"
sync_bypass
expect "-n add -host $host $second -proto1"

# A replacement belonging to another client is not ours to remove, even
# when it uses the same protocol flag and gateway on another interface.
echo "$host $second UGHS1 en7" > "$RUN/route"
stop_bypass
expect ""
rm "$RUN/route"
start_bypass
expect "-n add -host $host $second -proto1"
echo "$host $second UGHS en1" > "$RUN/route"
stop_bypass
expect ""
rm "$RUN/route"
start_bypass
expect "-n add -host $host $second -proto1"
for snapshot in empty error; do
    touch "$RUN/$snapshot"
    if stop_bypass 2>/dev/null; then exit 1; fi
    expect ""
    rm "$RUN/$snapshot"
done
gateway=
touch "$RUN/fail-once"
ZP=
for tick in 1 2 3 4 5 6 7 8; do poll_bypass; done
expect "-n delete -host $host $second
-n delete -host $host $second"
test ! -e "$RUN/route"

# Start during DHCP, then recover when a usable default appears.
ZP=456
start_bypass
expect ""
gateway=$first
sync_bypass
expect "-n add -host $host $first -proto1"
stop_bypass
expect "-n delete -host $host $first"
echo "macOS tunnel bypass tests passed"
