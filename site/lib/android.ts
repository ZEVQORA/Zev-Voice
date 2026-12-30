// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.31",
  url: "/downloads/Zev-Voice-0.31-Android.apk",
  sha256: "73dd4ea94dcfe14dd91025a07f398261c96ff8283e3ae8f56081286acdfbe9d1",
};
