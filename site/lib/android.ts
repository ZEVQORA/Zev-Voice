// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.14",
  url: "/downloads/Zev-Voice-0.14-Android.apk",
  sha256: "335ff9152a4b4d930d5a4fc7d89245bd4855c5e697968f1234d8d016c1a1762f",
};
