#!/bin/sh
set -eu
umask 077
cd /opt/yeolo
export HOME=/root AWS_EC2_METADATA_DISABLED=true
exec /usr/bin/python3 -I scripts/deploy.py "$@"
