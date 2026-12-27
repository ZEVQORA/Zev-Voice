// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.19",
  url: "/downloads/Zev-Voice-0.19-Android.apk",
  sha256: "900016ff566f35501c36962493fe569e36d5c2cdc0787558e8ad5c78a7909e90",
};
