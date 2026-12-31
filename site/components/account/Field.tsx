"use client";
import { useLayoutEffect, useRef, useState, type ReactNode } from "react";
import { useLang } from "@/lib/i18n";

/** One labelled line to fill in, with what is wrong with it right below. What is typed stays in the browser's own field. */
export default function Field({ name, label, note, bad, loud, by, ...rest }: {
  name: string; label: string; note?: ReactNode; bad?: boolean; /** Read out at once: the reader is already in this field. */ loud?: boolean; /** Described by the note of another field. */ by?: string;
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
        {/* Pressing it does not take the reader, or a phone's keys, away from the field. */}
        {secret && <button type="button" onMouseDown={(e) => e.preventDefault()} onClick={turn}>{show ? t.auth.hide : t.auth.show}<span className="sr-only"> · {label}</span></button>}
      </div>
      {note && <p key={bad ? "bad" : "hint"} id={`${name}-note`} className="ae-note" data-bad={bad ? "" : undefined} role={bad && loud ? "alert" : undefined}>{note}</p>}
    </div>
  );
}
