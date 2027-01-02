// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.38",
  url: "/downloads/Zev-Voice-0.38-Android.apk",
  sha256: "56e84831df85ed41d11768a68b421290f5bb6b84644956883f66932e4cbe1c58",
};
