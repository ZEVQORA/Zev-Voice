export type Program = { p: WebGLProgram; u: (name: string) => WebGLUniformLocation | null };

/** Hands both shaders to the driver without waiting for it. */
function start(gl: WebGLRenderingContext, vs: string, fs: string) {
  const p = gl.createProgram();
  if (!p) return null;
  for (const [type, src] of [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]] as const) {
    const s = gl.createShader(type);
    if (!s) return null;
    gl.shaderSource(s, src);
    gl.compileShader(s);
    gl.attachShader(p, s);
  }
  gl.linkProgram(p);
  return p;
}
function finish(gl: WebGLRenderingContext, p: WebGLProgram | null): Program | null {
  if (!p) return null;
  if (!gl.getProgramParameter(p, gl.LINK_STATUS) && !gl.isContextLost()) {
    console.error(gl.getProgramInfoLog(p), ...(gl.getAttachedShaders(p) ?? []).map((s) => gl.getShaderInfoLog(s)));
    return null;
  }
  gl.useProgram(p);
  const b = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, b);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
  const a = gl.getAttribLocation(p, "p");
  gl.enableVertexAttribArray(a);
  gl.vertexAttribPointer(a, 2, gl.FLOAT, false, 0, 0);
  const cache = new Map<string, WebGLUniformLocation | null>();
  const u = (n: string) => {
    if (!cache.has(n)) cache.set(n, gl.getUniformLocation(p, n));
    return cache.get(n) ?? null;
  };
  return { p, u };
}
export const makeProgram = (gl: WebGLRenderingContext, vs: string, fs: string) => finish(gl, start(gl, vs, fs));

/** The same for a heavy shader: the page stays free to move while the driver works on it. */
export async function makeProgramLater(gl: WebGLRenderingContext, vs: string, fs: string) {
  const ext = gl.getExtension("KHR_parallel_shader_compile"), p = start(gl, vs, fs);
  if (ext && p) for (let i = 0; i < 400 && !gl.isContextLost() && !gl.getProgramParameter(p, ext.COMPLETION_STATUS_KHR); i++) await new Promise((r) => setTimeout(r, 16));
  return finish(gl, p);
}
export const VS = "attribute vec2 p;varying vec2 v;void main(){v=p*.5+.5;gl_Position=vec4(p,0.,1.);}";
