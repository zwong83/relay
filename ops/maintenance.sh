#!/bin/bash
set -eu
until pg_isready -q -U postgres; do sleep 3; done
pgbackrest --stanza=relay stanza-create
while true; do
    pgbackrest --stanza=relay --type=full backup
    pgbackrest --stanza=relay check
    month=$(date -u +%Y-%m)
    if [ "$(cat /var/lib/pgbackrest/last-drill 2>/dev/null || true)" != "$month" ]; then
        drill=$(mktemp -d)
        start=$(date +%s)
        pgbackrest --stanza=relay --pg1-path="$drill" --type=immediate --target-action=promote restore
        pg_ctl -D "$drill" -o "-c listen_addresses='' -c archive_mode=off -k $drill -p 5440" -w -t 14400 start
        until [ "$(psql -h "$drill" -p 5440 -U postgres -d relay -Atc 'select pg_is_in_recovery()')" = f ]; do
            [ $(($(date +%s)-start)) -lt 14400 ] || exit 1
            sleep 1
        done
        psql -h "$drill" -p 5440 -U postgres -d relay -v ON_ERROR_STOP=1 -c 'begin; create temporary table rehearsal(ok boolean); rollback;'
        pg_ctl -D "$drill" -m fast -w stop
        case "$drill" in /tmp/tmp.*) rm -rf -- "$drill";; esac
        echo "Isolated restore took $(($(date +%s)-start)) seconds"
        echo "$month" > /var/lib/pgbackrest/last-drill
    fi
    sleep 86400
done
