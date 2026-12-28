/** What a page may load (qpay.mn: the marks of the banks on /pay) and whom it may talk to. `scripts`: which scripts inside the page may run. */
export const policy = (scripts: string) =>
  `default-src 'self'; script-src 'self' ${scripts}; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob: https://qpay.mn; font-src 'self' data:; connect-src 'self' https://identitytoolkit.googleapis.com https://securetoken.googleapis.com ${process.env.NEXT_PUBLIC_ZEV_API ?? "https://zev-voice-api-lovat.vercel.app"}; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'`;
