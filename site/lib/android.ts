// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.30",
  url: "/downloads/Zev-Voice-0.30-Android.apk",
  sha256: "6ac66d96e75e5aadc759dac2083dbc3c65268f9fb1d9096020f81733582e59ab",
};
