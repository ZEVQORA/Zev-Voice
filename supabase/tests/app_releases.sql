-- Disposable local PostgreSQL only. Requires anon and authenticated roles.
begin;
do $$
begin
  if exists (select from public.app_releases) then raise exception 'Expected empty table'; end if;
  begin
    insert into public.app_releases(platform, version, url) values ('ios','1.0','http://example.invalid');
    raise exception 'HTTP accepted';
  exception when check_violation then null; end;
  begin
    insert into public.app_releases(platform, version, url, state) values ('ios','1.0','https://example.invalid','published');
    raise exception 'Missing timestamp accepted';
  exception when check_violation then null; end;
end $$;

insert into public.app_releases values
  ('android','1.0','https://example.invalid/a','published',now()),
  ('ios','1.0','https://example.invalid/b','draft',null),
  ('ios','2.0','https://example.invalid/c','published',now()+interval '1 day');

do $$
declare client text;
begin
  foreach client in array array['anon','authenticated'] loop
    execute format('set local role %I', client);
    if (select count(*) from public.app_releases) <> 1
      or not exists (select from public.app_releases where platform='android')
      then raise exception 'Unexpected release visibility for %', client; end if;
    if has_table_privilege(current_user, 'public.app_releases', 'INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER')
      then raise exception 'Extra privilege for %', client; end if;
    begin
      delete from public.app_releases;
      raise exception 'Delete allowed';
    exception when insufficient_privilege then null; end;
    reset role;
  end loop;
end $$;
rollback;
