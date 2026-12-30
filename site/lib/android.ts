// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.33",
  url: "/downloads/Zev-Voice-0.33-Android.apk",
  sha256: "5a34add129ae0c5013759c54ab1b37850193955090d9ce8f8c20b2b5fbc5dec6",
};
