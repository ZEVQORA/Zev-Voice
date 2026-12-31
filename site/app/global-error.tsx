"use client";
import "./globals.css";
import PageError from "./error";

/** The frame around the pages broke: this one brings its own. */
export default function GlobalError() {
  return <html lang="mn" data-tone="day" data-intro="done"><body><PageError /></body></html>;
}
