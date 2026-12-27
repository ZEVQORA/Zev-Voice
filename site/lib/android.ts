// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.22",
  url: "/downloads/Zev-Voice-0.22-Android.apk",
  sha256: "b4dc18e6fe2005ac531385dacc034faed92f7f9d91fb7b301b600f3841f39db6",
};
