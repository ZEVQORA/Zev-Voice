// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.24",
  url: "/downloads/Zev-Voice-0.24-Android.apk",
  sha256: "cd21f9d34452b5c0c175752ed4d09708ebcb136d827c645f1b5ba48ea936baba",
};
