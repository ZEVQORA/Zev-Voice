// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.23",
  url: "/downloads/Zev-Voice-0.23-Android.apk",
  sha256: "5accffbba82578571a0ce143674c3ab02ca797a062c7b61a11aff458546f1538",
};
