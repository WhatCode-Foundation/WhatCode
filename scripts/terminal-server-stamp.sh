#!/usr/bin/env bash
# Prints one hash of everything the terminal server is built from.
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../terminal-server"
find . -type f \( -name '*.go' ! -name '*_test.go' -o -name go.mod -o -name go.sum -o -name VERSION \) |
  LC_ALL=C sort | xargs sha256sum | sha256sum | cut -d' ' -f1
