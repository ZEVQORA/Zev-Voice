// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.16",
  url: "/downloads/Zev-Voice-0.16-Android.apk",
  sha256: "1c4db4fa5f0a0952d90dff77e871f0627c9a47528e04b35a2ae889e82aba5f1d",
};
