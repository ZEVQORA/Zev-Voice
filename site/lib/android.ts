// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.21",
  url: "/downloads/Zev-Voice-0.21-Android.apk",
  sha256: "a9545c23d32d0af1c39bb48db4f663c865fe40539a98941d2efd86714ff10638",
};
