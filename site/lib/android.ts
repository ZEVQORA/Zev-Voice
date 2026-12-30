// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.34",
  url: "/downloads/Zev-Voice-0.34-Android.apk",
  sha256: "90aaa917b513fc538a9fbf6c2735c76dac291a983285ee3f7f39b5319b1788d8",
};
