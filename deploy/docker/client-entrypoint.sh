#!/bin/sh
set -eu

# Compose does not provide a replica ordinal. The simulate service is one
# scaled Compose service, so each replica claims profile A or B by taking an
# exclusive flock on one of two files in the shared /state volume. The lock is
# held by fd 9 for the lifetime of the client and is released automatically if
# the container exits or crashes.
if [ "${MODE:-}" = "simulate" ] && [ -z "${CLIENT_PROFILE:-}" ]; then
  mkdir -p /state
  while [ -z "${CLIENT_PROFILE:-}" ]; do
    for profile in A B; do
      exec 9>"/state/profile-$profile.lock"
      if flock -n 9; then
        export CLIENT_PROFILE="$profile"
        break
      fi
      exec 9>&-
    done
    if [ -z "${CLIENT_PROFILE:-}" ]; then
      sleep 1
    fi
  done
fi

exec /app/bin/client
