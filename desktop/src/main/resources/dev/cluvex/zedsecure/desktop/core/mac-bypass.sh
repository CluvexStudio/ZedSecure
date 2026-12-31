# Included in the privileged tunnel helper. Only accept individual IPv4
# addresses from the app. Keep ownership records in the helper's private dir.
start_bypass() {
    BYPASS_TICKS=0
    : > "$RUN/owned"
    awk -F '[.]' '
        NF == 4 && !/[^0-9.]/ {
            for (i = 1; i <= 4; i++)
                if ($i == "" || length($i) > 3 || $i > 255 || $i ~ /^0[0-9]/) next
            if (!seen[$0]++) print
        }
    ' "$CTRL/bypass" > "$RUN/bypass"
    sync_bypass
}

poll_bypass() {
    [ -s "$RUN/bypass" ] || return 0
    # The helper already wakes every 250 ms. Recheck routes about every two seconds.
    BYPASS_TICKS=$((BYPASS_TICKS + 1))
    [ "$BYPASS_TICKS" -ge 8 ] || return 0
    BYPASS_TICKS=0
    if [ -n "$ZP" ]; then sync_bypass; else stop_bypass; fi
}

sync_bypass() (
    [ -s "$RUN/bypass" ] || return 0
    # A Wi-Fi handoff can change the gateway without changing the interface.
    # One snapshot also catches routes dropped by macOS during a DHCP renewal.
    table=$(LC_ALL=C netstat -rn -f inet 2>/dev/null) || return 1
    changes=$(printf '%s\n' "$table" | awk -v mode="${1:-}" '
        FILENAME == ARGV[1] { want[$1] = 1; next }
        FILENAME == ARGV[2] { owned[$1] = $2; iface[$1] = $3; next }
        $1 == "Destination" && $2 == "Gateway" && $3 == "Flags" && $4 == "Netif" { header = 1; next }
        $3 ~ /I/ { next }  # Interface-scoped routes belong to other clients.
        $1 == "default" && !gw && $3 ~ /U/ && $3 ~ /G/ && $2 ~ /^[0-9.]+$/ && NF >= 4 && $4 !~ /^(utun|lo)/ {
            gw = $2; dev = $4
        }
        $1 in want && $3 ~ /H/ {
            present[$1] = 1
            # The -proto1 flag alone does not prove ownership.
            if ($3 ~ /1/ && $3 ~ /S/ && $3 ~ /G/ && $2 == owned[$1] && $4 == iface[$1]) current[$1] = 1
        }
        END {
            # Do not forget owned routes when a routing snapshot is unreadable.
            if (!header) exit 1
            # Emit host, old gateway, new gateway and target interface.
            if (mode == "stop") gw = dev = "-"
            if (!gw) exit
            for (ip in want) {
                if (ip in current) {
                    if (owned[ip] != gw || iface[ip] != dev) print ip, owned[ip], gw, dev
                } else if (!(ip in present) && mode != "stop") {
                    print ip, "-", gw, dev
                } else if (owned[ip] && owned[ip] != "-") {
                    print ip, "-", "-", "-"
                }
            }
        }
    ' "$RUN/bypass" "$RUN/owned" -) || return 1
    [ -n "$changes" ] || return 0

    failed=0
    while read -r ip old new dev; do
        if [ "$old" != "-" ] && ! route -n delete -host "$ip" "$old" >/dev/null 2>&1; then
            failed=1
            continue
        fi
        if [ "$new" != "-" ] && ! route -n add -host "$ip" "$new" -proto1 >/dev/null 2>&1; then
            failed=1
            [ "$old" != "-" ] || continue
            new=-
        fi
        printf '%s %s %s\n' "$ip" "$new" "$dev" >> "$RUN/owned"
    done <<EOF
$changes
EOF
    return "$failed"
)

stop_bypass() {
    if [ -s "$RUN/owned" ] && ! sync_bypass stop; then
        sleep 0.2
        sync_bypass stop || { echo "could not remove all tunnel bypass routes" >&2; return 1; }
    fi
    rm -f "$RUN/bypass" "$RUN/owned"
}
