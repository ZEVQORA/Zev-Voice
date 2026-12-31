-- Daily voice limits. Holds counts only: no audio, no text, no device data.
create table public.voice_usage (
  user_id uuid not null references auth.users (id) on delete cascade,
  day date not null,
  requests integer not null default 0 check (requests >= 0),
  seconds numeric(9, 2) not null default 0 check (seconds >= 0),
  primary key (user_id, day)
);

alter table public.voice_usage enable row level security;
revoke all privileges on table public.voice_usage from public, anon, authenticated;
grant select on table public.voice_usage to authenticated;

create policy read_own_voice_usage on public.voice_usage
  for select to authenticated
  using ((select auth.uid()) = user_id);

-- Limits and the all-users total live outside the exposed API schema.
create schema if not exists private;
revoke all on schema private from public, anon, authenticated;

create table private.voice_limits (
  id boolean primary key default true check (id),
  user_requests integer not null default 300 check (user_requests >= 0),
  user_seconds numeric not null default 1800 check (user_seconds >= 0),
  -- Spending ceiling: 36000 s a day is 600 minutes, about $1.9 of gemini-transcribe-1.
  total_seconds numeric not null default 36000 check (total_seconds >= 0),
  total_requests integer not null default 20000 check (total_requests >= 0)
);
insert into private.voice_limits default values;

create table private.voice_totals (
  day date primary key,
  requests integer not null default 0,
  seconds numeric not null default 0
);

-- Counts one request for the signed-in caller, or refuses it and counts nothing.
create function public.consume_voice_quota(p_seconds numeric)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller uuid := (select auth.uid());
  today date := (now() at time zone 'Asia/Ulaanbaatar')::date;
  lim private.voice_limits;
  used public.voice_usage;
  total private.voice_totals;
begin
  if caller is null then
    raise exception 'not signed in' using errcode = '42501';
  end if;
  if p_seconds is null or p_seconds < 0 or p_seconds > 120 then
    raise exception 'p_seconds must be between 0 and 120' using errcode = '22023';
  end if;
  select * into strict lim from private.voice_limits;

  -- Row locks make simultaneous requests wait for each other: user row first, then the total.
  insert into public.voice_usage (user_id, day) values (caller, today) on conflict do nothing;
  select * into used from public.voice_usage where user_id = caller and day = today for update;
  if used.requests + 1 > lim.user_requests or used.seconds + p_seconds > lim.user_seconds then
    return jsonb_build_object('allowed', false, 'reason', 'user');
  end if;

  insert into private.voice_totals (day) values (today) on conflict do nothing;
  select * into total from private.voice_totals where day = today for update;
  if total.requests + 1 > lim.total_requests or total.seconds + p_seconds > lim.total_seconds then
    return jsonb_build_object('allowed', false, 'reason', 'total');
  end if;

  update public.voice_usage set requests = requests + 1, seconds = seconds + p_seconds
    where user_id = caller and day = today;
  update private.voice_totals set requests = requests + 1, seconds = seconds + p_seconds where day = today;
  return jsonb_build_object('allowed', true, 'seconds_left', lim.user_seconds - used.seconds - p_seconds,
                            'requests_left', lim.user_requests - used.requests - 1);
end;
$$;

revoke all on function public.consume_voice_quota(numeric) from public, anon;
grant execute on function public.consume_voice_quota(numeric) to authenticated;
