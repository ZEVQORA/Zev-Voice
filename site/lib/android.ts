// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.27",
  url: "/downloads/Zev-Voice-0.27-Android.apk",
  sha256: "4fa38479615af7945b088d97999a60ca5238bf1d3fe5255307630c2abfd32dbf",
};
