// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.26",
  url: "/downloads/Zev-Voice-0.26-Android.apk",
  sha256: "4625b46109bea5beaa1e144b59c0a3b78c5977c96ae53a6a60d9688b95a7709d",
};
