// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.36",
  url: "/downloads/Zev-Voice-0.36-Android.apk",
  sha256: "5c276670fbf79b21688ee79a27fce19f3cda3c8c7ed7a8c9c22fd3e5d13497ef",
};
