-- Disposable local database only (see supabase/README.md). Everything is rolled back.
\set ON_ERROR_STOP on
begin;
insert into auth.users (id) values ('00000000-0000-0000-0000-00000000000a'), ('00000000-0000-0000-0000-00000000000b');
update private.voice_limits set user_requests = 3, user_seconds = 50, total_seconds = 70;

create function pg_temp.be(who text) returns void language sql as
  $$ select set_config('request.jwt.claims', json_build_object('sub', who, 'role', 'authenticated')::text, true) $$;
create function pg_temp.refused(q text, code text) returns boolean language plpgsql as
  $$ begin execute q; return false; exception when others then return sqlstate = code; end $$;

set local role authenticated;
select pg_temp.be('00000000-0000-0000-0000-00000000000a');
do $$ begin
  assert (public.consume_voice_quota(30) ->> 'allowed')::boolean, 'first call is allowed';
  assert (public.consume_voice_quota(30) ->> 'reason') = 'user', 'seconds limit';
  assert (select requests = 1 and seconds = 30 from public.voice_usage), 'a refused call is not counted';
  assert (public.consume_voice_quota(0) ->> 'allowed')::boolean, 'text request';
  assert (public.consume_voice_quota(1) ->> 'requests_left')::int = 0, 'third request is the last';
  assert not (public.consume_voice_quota(0) ->> 'allowed')::boolean, 'request limit';
  assert pg_temp.refused('select public.consume_voice_quota(-5)', '22023'), 'negative seconds';
  assert pg_temp.refused('select public.consume_voice_quota(null)', '22023'), 'null seconds';
  assert pg_temp.refused('update public.voice_usage set seconds = 0', '42501'), 'usage cannot be reset';
  assert pg_temp.refused('delete from public.voice_usage', '42501'), 'usage cannot be deleted';
  assert pg_temp.refused('select * from private.voice_limits', '42501'), 'limits are private';
end $$;

select pg_temp.be('00000000-0000-0000-0000-00000000000b');
do $$ begin
  assert (select count(*) = 0 from public.voice_usage), 'other users are invisible';
  assert (public.consume_voice_quota(45) ->> 'reason') = 'total', 'all-users ceiling';
  assert (public.consume_voice_quota(10) ->> 'allowed')::boolean, 'still room for a short one';
end $$;

select set_config('request.jwt.claims', '', true);
do $$ begin assert pg_temp.refused('select public.consume_voice_quota(1)', '42501'), 'no user, no quota'; end $$;
reset role;
set local role anon;
do $$ begin
  assert pg_temp.refused('select public.consume_voice_quota(1)', '42501'), 'anon cannot call';
  assert pg_temp.refused('select * from public.voice_usage', '42501'), 'anon cannot read';
end $$;
reset role;
delete from auth.users where id = '00000000-0000-0000-0000-00000000000a';
do $$ begin assert (select count(*) = 1 from public.voice_usage), 'deleting an account deletes its usage'; end $$;
rollback;
\echo voice_usage: ok
