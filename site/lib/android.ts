// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.29",
  url: "/downloads/Zev-Voice-0.29-Android.apk",
  sha256: "104952c111e070f29a96c0a5fa8fbd8b4f91f59d3ee03c4088ec065d197de078",
};
