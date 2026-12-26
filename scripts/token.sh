#!/bin/sh
# Prints an access token for the demo service account of the local stack.
set -eu
auth="${AUTH:-http://localhost:${COUNTERPOST_AUTH_PORT:-8180}}"
curl -sSf "$auth/realms/counterpost/protocol/openid-connect/token" \
  -d grant_type=client_credentials -d client_id=demo-service -d client_secret=demo-service-secret |
  sed 's/.*"access_token":"\([^"]*\)".*/\1/'
