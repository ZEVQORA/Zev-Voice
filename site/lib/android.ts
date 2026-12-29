// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.28",
  url: "/downloads/Zev-Voice-0.28-Android.apk",
  sha256: "8355e5575fd59c0b31db603098cf453afc6b6b2645adcd4e5f2a1b3fbf7a7787",
};
