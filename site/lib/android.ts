// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.37",
  url: "/downloads/Zev-Voice-0.37-Android.apk",
  sha256: "f796a4973ed2b828a666ba4ccfcefde19c247ac0834d12a3c69e45224cd1abd0",
};
