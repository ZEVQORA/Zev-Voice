# ZEV Voice download metadata

Apply only migrations/20261219134224_create_app_releases.sql to the dedicated ZEV Voice project. It creates an empty table. No Android or iOS artifact has been published by this migration.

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
