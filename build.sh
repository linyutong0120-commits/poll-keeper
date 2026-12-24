#!/bin/sh
# Build the flashable module zip from module/ sources.
set -e
cd "$(dirname "$0")/module"
zip -r ../poll-keeper-generic-1.0.zip module.prop customize.sh service.sh action.sh uninstall.sh webroot
echo "built: poll-keeper-generic-1.0.zip"
