# ZEV Voice database (not in use)

Since 2026-12-22 sign-in and daily limits run on Firebase (`firebase/firestore.rules`, `docs/deploy.md`). The server still accepts `ZEV_AUTH_MODE=supabase` as a fallback; the apps do not.

A new project needs only `voice_usage`; the site now keeps its download links in Firestore, so `app_releases` is optional. State of the hosted project (`tfmpmnapmazsxxuhhvnr`, Ireland):

| File | What it creates | Hosted project |
|---|---|---|
| `20261219134224_create_app_releases.sql` | `public.app_releases`, download links for the site | not needed |
| `20261222130000_create_voice_usage.sql` | `public.voice_usage`, `private.voice_limits`, `consume_voice_quota()` | applied 2026-12-22 |

Test both in a throwaway local PostgreSQL 15+ (starts and deletes its own server):

```bash
supabase/tests/local.sh
```

Apply the second one from the Supabase SQL editor or with `supabase db push`. Then, in the dashboard:

1. Authentication > Sign In / Providers: email on, anonymous sign-ins off.
2. Authentication > Email Templates > Magic Link: include `{{ .Token }}`, because the apps ask for the code.
3. The built-in mail sender only reaches project members and a few mails per hour. Real users need custom SMTP.

Change the daily limits without a new release:

```sql
update private.voice_limits set user_seconds = 1800, user_requests = 300, total_seconds = 36000;
```

## Download metadata

`app_releases` starts empty. No Android or iOS artifact has been published by this migration.

Use the project URL and publishable key only. For each platform (android or ios), query the latest visible row. With a Supabase JS client:

```js
const {data, error} = await supabase.from('app_releases')
  .select('platform,version,url,published_at')
  .eq('platform', platform).eq('state', 'published')
  .order('published_at', {ascending: false})
  .order('version', {ascending: false})
  .limit(1).maybeSingle()
```

If the query fails, returns no row, or the URL fails a site-side HTTPS and trusted-host check, show **Coming soon** without a clickable download. Avoid long-lived static caches. Never embed elevated keys or signed private URLs. The Data API must expose public for this read.

A trusted operator can maintain rows through a privileged database connection. Use a dotted version such as 1.0.0 and an actual verified public HTTPS destination. Drafts have a null published_at. Set state and timestamp together. Future timestamps stay hidden until due. The version tie-breaker is lexical. Use distinct publish times for successive releases.

Local verification only: in a disposable empty PostgreSQL database with anon and authenticated roles, apply the migration then run tests/app_releases.sql as the owner with role-switch permission and stop on error. Synthetic fixtures are rolled back. Never run the test on a hosted project.
