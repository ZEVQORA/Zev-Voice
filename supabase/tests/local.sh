#!/usr/bin/env bash
# Runs every migration and SQL test in a throwaway local PostgreSQL. Never touches a hosted project.
set -euo pipefail
cd "$(dirname "$0")/.."
bin="${PG_BIN:-$(ls -d /usr/lib/postgresql/*/bin | tail -1)}"
dir="$(mktemp -d)"; run=(); [ "$(id -u)" = 0 ] && { chown postgres "$dir"; run=(runuser -u postgres --); }
trap '"${run[@]}" "$bin/pg_ctl" -D "$dir/db" -m immediate stop >/dev/null 2>&1 || true; rm -rf "$dir"' EXIT
"${run[@]}" "$bin/initdb" -D "$dir/db" -U postgres -A trust >/dev/null
"${run[@]}" "$bin/pg_ctl" -D "$dir/db" -w -o "-k $dir -c listen_addresses=''" start >/dev/null
sql() { "${run[@]}" psql -X -q -h "$dir" -U postgres -v ON_ERROR_STOP=1 "$@"; }
# The parts of Supabase the migrations rely on.
sql <<'SQL'
create role anon nologin; create role authenticated nologin;
create schema auth; grant usage on schema auth to anon, authenticated;
create table auth.users (id uuid primary key);
create function auth.uid() returns uuid language sql stable as
  $$ select nullif(nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'sub', '')::uuid $$;
SQL
for f in migrations/*.sql; do sql -1 < "$f"; done
for f in tests/*.sql; do sql < "$f" >/dev/null && echo "ok $f"; done

# 20 simultaneous requests against a limit of 5 must count exactly 5.
sql -c "insert into auth.users values ('00000000-0000-0000-0000-00000000000c'); update private.voice_limits set user_requests = 5"
for _ in $(seq 20); do
  sql -At -c "set role authenticated" -c "set request.jwt.claims = '{\"sub\":\"00000000-0000-0000-0000-00000000000c\"}'" \
    -c "select public.consume_voice_quota(1) ->> 'allowed'" &
done | sort | uniq -c
wait
[ "$(sql -At -c 'select requests from public.voice_usage')" = 5 ] && echo "ok concurrent requests"
