// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.11",
  url: "/downloads/Zev-Voice-0.10-Android.apk",
  sha256: "bf2cacb2c81580dc852fbcd37fca60af24993ef6072b654faa8706d6204bc286",
};
