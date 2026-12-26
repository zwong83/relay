#!/bin/bash
set -eu
psql -v ON_ERROR_STOP=1 --username postgres --dbname relay <<'SQL'
\getenv app_pass RELAY_APP_PASSWORD
create role relay login password :'app_pass';
grant connect on database relay to relay;
grant usage,create on schema public to relay;
SQL
