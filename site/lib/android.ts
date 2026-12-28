// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.25",
  url: "/downloads/Zev-Voice-0.25-Android.apk",
  sha256: "34962d004aa10e11c3494e024f55d974aeef14a7d93a4d8920e4e26e95d94f4d",
};
