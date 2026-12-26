// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.15",
  url: "/downloads/Zev-Voice-0.15-Android.apk",
  sha256: "c9c0f9a800ff35ed5794b115122331e63a6b99cfc6ab22627527228ca466aee0",
};
