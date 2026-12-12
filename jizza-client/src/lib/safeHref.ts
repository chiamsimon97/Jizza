/** Link schemes a link built from data may use. Everything else (javascript:, data:, vbscript:, ...) is dropped. */
const SAFE_PROTOCOLS = new Set(['http:', 'https:', 'mailto:'])

/**
 * Returns the link when it is safe to put in an href or open, else undefined.
 * Safe means a web or mail link, or a path inside the app. React 18 does not block
 * javascript: links, so every href that comes from data goes through here.
 * The URL parser is the browser's own, so tricks like leading spaces, tabs or
 * mixed case in the scheme are read the same way the browser would read them.
 */
export function safeHref(url: unknown): string | undefined {
  if (typeof url !== 'string' || url.trim() === '') return undefined
  try {
    const base = typeof window !== 'undefined' ? window.location.origin : 'http://localhost'
    const u = new URL(url, base)
    return SAFE_PROTOCOLS.has(u.protocol) ? url : undefined
  } catch {
    return undefined
  }
}
