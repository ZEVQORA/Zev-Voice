// Ships atomically with the site. A published Firestore release takes precedence.
// Built with `gradle :app:assembleRelease -PzevApiBaseUrl=…` and signed with the Zev Voice key (docs/deploy.md).
export const androidBeta = {
  version: "0.13",
  url: "/downloads/Zev-Voice-0.13-Android.apk",
  sha256: "5d2a7b209e09f32f88ff85adc1834a472cfc2f31bc91c899dea267459ff1b6c7",
};
