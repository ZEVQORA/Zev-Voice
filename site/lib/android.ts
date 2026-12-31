// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.35",
  url: "/downloads/Zev-Voice-0.35-Android.apk",
  sha256: "0b013a0042e0ffeaa43a5ad3e6d81ccb3841b805e621da172ed795a4e2e56e38",
};
