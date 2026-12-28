"use client";
import { useLayoutEffect, useRef, useState, type ReactNode } from "react";
import { useLang } from "@/lib/i18n";

const LINES = {
  mail: "M4.5 5.500h15a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2ZM3 7.300l7.700 5.600a2.200 2.200 0 0 0 2.600 0L21 7.300",
  lock: "M6.500 10.500h11a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2h-11a2 2 0 0 1-2-2v-6a2 2 0 0 1 2-2ZM8 10.500V7.500a4 4 0 0 1 8 0v3M12 14.500v2",
  phone: "M8.500 2.800h7a2 2 0 0 1 2 2v14.400a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2V4.800a2 2 0 0 1 2-2ZM10.700 18.200h2.600",
  check: "M12 2.800a9.200 9.200 0 1 0 0 18.400 9.200 9.200 0 0 0 0-18.400ZM7.900 12.300l2.800 2.800 5.500-5.900",
};
export const Icon = ({ is }: { is: keyof typeof LINES }) => <svg className="ae-icon" viewBox="0 0 24 24" aria-hidden><path d={LINES[is]} /></svg>;

/** One labelled line to fill in, with what is wrong with it right below. What is typed stays in the browser's own field. */
export default function Field({ name, label, note, bad, loud, by, icon, ...rest }: {
  name: string; label: string; note?: ReactNode; bad?: boolean; /** Read out at once: the reader is already in this field. */ loud?: boolean; /** Described by the note of another field. */ by?: string; icon?: keyof typeof LINES;
} & Omit<React.InputHTMLAttributes<HTMLInputElement>, "name">) {
  const { t } = useLang(), [show, setShow] = useState(false), secret = rest.type === "password";
  const box = useRef<HTMLInputElement>(null), caret = useRef<[number | null, number | null] | null>(null);
  useLayoutEffect(() => { if (caret.current) { box.current?.setSelectionRange(...caret.current); caret.current = null; } }, [show]);
  const turn = () => { const b = box.current; if (b && document.activeElement === b) caret.current = [b.selectionStart, b.selectionEnd]; setShow(!show); };
  return (
    <div className="ae-field">
      <div className="ae-box" data-bad={bad ? "" : undefined}>
        {/* The label comes first for a reader and lies over the field for the eye. It steps up when there is something in the field, and never goes away; the blank placeholder tells the styles which it is. */}
        <label htmlFor={name}>{label}</label>
        <input ref={box} id={name} name={name} required spellCheck={false} autoCapitalize="none" autoCorrect="off" placeholder=" " {...rest} type={secret && show ? "text" : rest.type} aria-invalid={bad || undefined} aria-describedby={by ?? (note ? `${name}-note` : undefined)} />
        <Icon is={icon ?? (secret ? "lock" : "mail")} />
        {/* Pressing it does not take the reader, or a phone's keys, away from the field. */}
        {secret && <button type="button" onMouseDown={(e) => e.preventDefault()} onClick={turn}>{show ? t.auth.hide : t.auth.show}<span className="sr-only"> · {label}</span></button>}
      </div>
      {note && <p key={bad ? "bad" : "hint"} id={`${name}-note`} className="ae-note" data-bad={bad ? "" : undefined} role={bad && loud ? "alert" : undefined}>{note}</p>}
    </div>
  );
}
