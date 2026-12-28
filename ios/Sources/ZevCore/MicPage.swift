#if !STORE
/// The small page that listens inside the keyboard. Apple gives a keyboard's own process no microphone, but WebKit
/// records in a process of its own. Only public API. The page loads nothing, keeps nothing and sends sound to nobody but
/// the keyboard: 16 kHz, 16 bit, mono, as it comes.
///
/// The idea and the order of the steps are from github.com/stephancill/ios-keyboard-dictation, © 2026 Stephan Cilliers,
/// MIT licence.
public enum MicPage {
    /// Never opened: it only gives the page the secure origin that a microphone needs. ".invalid" can belong to nobody.
    public static let origin = "https://zev-voice.invalid/"
    public static let html = """
    <!doctype html><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'"><script>
    const RATE = 16000, tell = (m) => window.webkit.messageHandlers.mic.postMessage(m);
    let close = () => {}, beat = 0;
    window.micAlive = () => { beat = performance.now(); };
    window.micStop = () => close();
    window.micStart = async (take) => {
      close();
      let over = false, stream, audio, source, node, quiet, watch;
      const session = navigator.audioSession, before = session?.type ?? "auto";
      const end = () => {
        if (over) return;
        over = true; clearInterval(watch);
        if (node) node.onaudioprocess = null;
        for (const n of [source, node, quiet]) n?.disconnect();
        stream?.getTracks().forEach((t) => t.stop());
        audio?.close().catch(() => {});
        try { if (session) session.type = before; } catch (_) {}
      };
      const lost = (why) => { if (!over) { end(); tell({ take, lost: why }); } };
      close = end;
      try {
        try { if (session) session.type = "play-and-record"; } catch (_) {}
        stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true } });
        if (over) return stream.getTracks().forEach((t) => t.stop());
        stream.getAudioTracks()[0].onended = () => lost("ended");
        audio = new AudioContext({ latencyHint: "interactive" });
        await audio.resume();
        node = audio.createScriptProcessor(1024, 1, 1); quiet = audio.createGain(); quiet.gain.value = 0;
        source = audio.createMediaStreamSource(stream);
        source.connect(node); node.connect(quiet); quiet.connect(audio.destination);
        audio.onstatechange = () => { if (audio.state !== "running") lost("audio-" + audio.state); };
        if (session) session.onstatechange = () => { if (session.state === "interrupted") lost("interrupted"); };
        // The keyboard went away or froze: never listen on alone.
        beat = performance.now(); watch = setInterval(() => { if (performance.now() - beat > 3000) lost("alone"); }, 500);
        const step = audio.sampleRate / RATE; let at = 0, sum = 0, n = 0;
        node.onaudioprocess = (e) => {
          const input = e.inputBuffer.getChannelData(0), out = new Int16Array(Math.ceil(input.length / step) + 1); let size = 0, power = 0;
          for (const v of input) {
            power += v * v; sum += v; n++; at++;
            if (at >= step) { at -= step; out[size++] = Math.max(-1, Math.min(1, sum / n)) * 32767; sum = n = 0; }
          }
          if (size) tell({ take, sound: btoa(String.fromCharCode(...new Uint8Array(out.buffer, 0, size * 2))), level: Math.min(1, Math.sqrt(power / input.length) * 6) });
        };
        tell({ take, open: audio.sampleRate });
      } catch (e) { if (!over) { end(); tell({ take, lost: String(e.name) }); } }
    };
    tell({ ready: true });
    </script>
    """
}
#endif
