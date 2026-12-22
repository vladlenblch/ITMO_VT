#!/bin/sh
set -eu
umask 077

plan_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
jmeter=${JMETER_BIN:-"$HOME/ITMO/servers/apache-jmeter-5.6.3/bin/jmeter"}
if [ ! -x "$jmeter" ] && [ -z "${JMETER_BIN:-}" ]; then jmeter=jmeter; fi
helios=s466468@se.ifmo.ru
if ! command -v "$jmeter" >/dev/null 2>&1; then
    printf '%s\n' 'Укажи путь к JMeter через JMETER_BIN.' >&2
    exit 1
fi

control_dir=$(mktemp -d /tmp/lab3-ssh.XXXXXX)
socket="$control_dir/ssh.sock"
cleanup() {
    ssh -p 2222 -S "$socket" -O exit "$helios" >/dev/null 2>&1 || true
    rm -f -- "$socket"
    rmdir "$control_dir"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

ssh -p 2222 -M -S "$socket" -o ControlPersist=no -o ServerAliveInterval=30 -o ServerAliveCountMax=3 -fN "$helios"
mkdir -p "$plan_dir/results"
run_dir=$(mktemp -d "$plan_dir/results/failure-checks.XXXXXX")
printf 'Результаты: %s\n' "$run_dir"
"$jmeter" -t "$plan_dir/failure-checks.jmx" "-JsshSocket=$socket" \
    "-Jout=$run_dir" -j "$run_dir/jmeter.log"
