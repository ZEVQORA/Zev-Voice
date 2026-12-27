/** The steppe: three layers, so that each scene can move them apart. */
export default function Land({ eager = true }: { eager?: boolean }) {
  return (
    <div className="land" aria-hidden>
      {(["far", "mid", "near"] as const).map((l) => (
        // eslint-disable-next-line @next/next/no-img-element
        <img key={l} className={`l-${l}`} src={`/art/steppe-${l}-1800.webp`} srcSet={`/art/steppe-${l}-1800.webp 1800w, /art/steppe-${l}-3600.webp 3600w`} sizes="(max-width:767px) 1500px, 160vw" alt="" width={1800} height={267} loading={eager ? "eager" : "lazy"} fetchPriority={eager ? "high" : "auto"} draggable={false} />
      ))}
    </div>
  );
}
