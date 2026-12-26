// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.12",
  url: "/downloads/Zev-Voice-0.12-Android.apk",
  sha256: "76bc04c79aee9f6b4f73fddcfb3d4598bba88768228efe520a20c5105555103c",
};
