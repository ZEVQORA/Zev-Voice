-- Public download metadata only. No seed data.
create table public.app_releases (
  platform text not null check (platform in ('android', 'ios')),
  version text not null check (
    length(version) <= 64 and version ~ '^[0-9]+([.][0-9]+){1,3}([-+][A-Za-z0-9.-]+)?$'
  ),
  url text not null check (
    length(url) <= 2048 and
    url ~ '^https://([A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?[.])+[A-Za-z]{2,63}([/?#][^[:space:][:cntrl:]]*)?$'
    and strpos(url, chr(92)) = 0
  ),
  state text not null default 'draft' check (state in ('draft', 'published')),
  published_at timestamptz,
  primary key (platform, version),
  check ((state = 'published') = (published_at is not null)),
  check (isfinite(published_at))
);

alter table public.app_releases enable row level security;
revoke all privileges on table public.app_releases from public, anon, authenticated;
grant select on table public.app_releases to anon, authenticated;

create policy read_published_releases on public.app_releases
  for select to anon, authenticated
  using (state = 'published' and published_at <= now());

create index app_releases_latest_idx
  on public.app_releases (platform, published_at desc, version desc)
  where state = 'published';
