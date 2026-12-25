// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.10",
  url: "/downloads/Zev-Voice-0.10-Android.apk",
  sha256: "91b133190e36302df175346341bbc1b681318668cd421abe9b843ee74a4d4c40",
};
