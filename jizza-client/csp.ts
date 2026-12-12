import { createHash } from 'node:crypto'
import type { Plugin } from 'vite'

/**
 * The Content-Security-Policy for the built app. The backend's own policy only covers /api
 * responses; the page itself (index.html) is served by Vite or a static host, so it carries its
 * policy in a <meta> tag that the build writes. Scripts may only come from this site, plus the
 * small theme script in index.html, allowed by its hash. The dev server is left alone, because
 * React's fast refresh and Vite's live reload need inline scripts there.
 */
export function cspFor(inlineScripts: string[]): string {
  const hashes = inlineScripts.map(s => `'sha256-${createHash('sha256').update(s, 'utf8').digest('base64')}'`)
  return [
    "default-src 'self'",
    `script-src 'self' ${hashes.join(' ')}`.trim(),
    // CodeMirror and the charts add <style> elements; Google Fonts serves the font CSS.
    "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com",
    "font-src 'self' data: https://fonts.gstatic.com",
    "img-src 'self' data: blob: https:",
    "media-src 'self' data: blob:",
    "connect-src 'self' ws: wss:",
    "frame-src 'self' blob:",
    "worker-src 'self' blob:",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
  ].join('; ')
}

/** Headers for every page Vite serves, in dev and preview: no other site may frame the app. */
export const pageHeaders: Record<string, string> = {
  'Content-Security-Policy': "frame-ancestors 'self'",
  'X-Content-Type-Options': 'nosniff',
}

const INLINE_SCRIPT = /<script(?![^>]*\bsrc=)[^>]*>([\s\S]*?)<\/script>/gi

/** Adds the policy to the built index.html, hashing the inline scripts it finds there. */
export function cspMetaTag(html: string): string {
  const inline = [...html.matchAll(INLINE_SCRIPT)].map(m => m[1])
  const meta = `<meta http-equiv="Content-Security-Policy" content="${cspFor(inline)}" />`
  return html.replace(/<meta charset="UTF-8" \/>/i, m => `${m}\n    ${meta}`)
}

export function cspPlugin(): Plugin {
  return {
    name: 'jizza-csp',
    apply: 'build',
    transformIndexHtml: { order: 'post', handler: cspMetaTag },
  }
}
