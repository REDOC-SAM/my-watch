#!/usr/bin/env bash
# Runs the rules' tests with nothing but a JDK 17 or newer: no Android, no phone, no watch.
set -euo pipefail
cd "$(dirname "$0")"; O=build/test; mkdir -p "$O"; S=app/src/main/java/app/mywatch
javac -encoding UTF-8 -d "$O" "$S"/{Settings,Protocol,Smart,History,Body,Payments,Gym,Plan,Pulse,Coach,FaceJob,Vitals,Alarms,Trends,Seen}.java app/test/*.java
pids=(); for t in app/test/*Test.java; do java -cp "$O" "app.mywatch.$(basename "$t" .java)" & pids+=($!); done
for p in "${pids[@]}"; do wait "$p"; done
echo "all tests passed"
