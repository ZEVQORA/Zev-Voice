import { KEEP, MARKER, MEMBER } from "./entry";

// Decides intro, language, motion and whether this tab is signed in before the first paint, so nothing flashes.
export const BOOT = `(function(){var h=document.documentElement;try{
if(matchMedia('(prefers-reduced-motion: reduce)').matches)h.setAttribute('data-reduced','');
var seen=localStorage.getItem('zev-seen');
h.dataset.intro=(seen||h.hasAttribute('data-reduced')||scrollY>10||location.hash||location.pathname!=='/')?'done':'play';
if(localStorage.getItem('zev-lang')==='en')h.setAttribute('data-lang-wait','');
}catch(e){h.dataset.intro='done'}
try{if(document.cookie.split('; ').some(function(v){return v.indexOf('${MARKER}=')===0})||JSON.parse(sessionStorage.getItem('${KEEP}')).refresh)h.setAttribute('${MEMBER}','')}catch(e){}})()`;
