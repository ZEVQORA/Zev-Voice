export function StatusBar({ dark = false }: { dark?: boolean }) {
  return (
    <div className={`sbar ${dark ? "dark" : ""}`} aria-hidden>
      <span>9:41</span>
      <svg viewBox="0 0 58 14"><path d="M1 9.500h2.600V13H1zM5.400 7H8v6H5.400zM9.800 4.300h2.600V13H9.800zM14.200 1.500h2.600V13h-2.600z" /><path d="M27 3.200c2.700 0 5.100 1 6.900 2.800l-1.500 1.700A7.700 7.700 0 0 0 27 5.500c-2.100 0-4 .8-5.400 2.200L20.100 6A9.700 9.700 0 0 1 27 3.200zm0 4.300c1.500 0 2.900.6 3.900 1.700L27 13.200l-3.900-4A5.300 5.300 0 0 1 27 7.500z" /><rect x="38.600" y="2" width="16" height="10.400" rx="3" fill="none" stroke="currentColor" strokeWidth="1" opacity=".5" /><rect x="40.300" y="3.700" width="11.500" height="7" rx="1.600" /><path d="M55.600 5.500v3.400c.8-.3 1.300-1 1.300-1.700s-.5-1.400-1.300-1.700z" opacity=".5" /></svg>
    </div>
  );
}
