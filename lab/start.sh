#!/usr/bin/env bash
. lab/setup.sh; setup apk/main.apk
bash lab/coldstart.sh 2>&1 | sed 's/^/RESULT /'
