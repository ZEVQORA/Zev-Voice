// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.20",
  url: "/downloads/Zev-Voice-0.20-Android.apk",
  sha256: "5d3290e7683ed637810931ba5c12c32aff81c86c374ce97d450279c0a6df62a6",
};
