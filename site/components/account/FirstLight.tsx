import { FIRST_LIGHT } from "@/lib/hour";

/** Goes first in a page with our sky in it: gives it the light of the hour in Ulaanbaatar before anything is painted. */
export default function FirstLight() { return <script dangerouslySetInnerHTML={{ __html: FIRST_LIGHT }} />; }
