// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.18",
  url: "/downloads/Zev-Voice-0.18-Android.apk",
  sha256: "9fc13d36a05ad0b78126774e3a9f87f727e5282843e815c4a9154ba8176f33f8",
};
