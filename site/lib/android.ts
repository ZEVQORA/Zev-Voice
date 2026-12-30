// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.32",
  url: "/downloads/Zev-Voice-0.32-Android.apk",
  sha256: "76618182cf23226d820ec157287b2c5c05e82a9965f4365f20d8e6fed00514f5",
};
