#!/bin/bash
set -euo pipefail

group=${1:-readiness}
expected=${2:-200}
[[ "$group" == readiness || "$group" == liveness || "$group" == video ]]

timeout 5s bash -ec '
    exec 3<>/dev/tcp/127.0.0.1/8081
    printf "GET /actuator/health/%s HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n" "$1" >&3
    read -r protocol status remainder <&3
    [[ "$protocol" == HTTP/* && "$status" == "$2" ]]
' probe "$group" "$expected"
