import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { cspFor, cspMetaTag } from '../../csp'

describe('the page Content-Security-Policy', () => {
  it('allows only this site and the hashed theme script to run', () => {
    const policy = cspFor(['console.log(1)'])
    const hash = createHash('sha256').update('console.log(1)').digest('base64')
    expect(policy).toContain(`script-src 'self' 'sha256-${hash}'`)
    expect(policy).not.toContain("'unsafe-eval'")
    expect(policy).not.toMatch(/script-src[^;]*'unsafe-inline'/)
    expect(policy).toContain("object-src 'none'")
    expect(policy).toContain("base-uri 'self'")
  })

  it('goes into index.html before its first script, hashing the theme script', () => {
    const html = readFileSync(resolve(__dirname, '../../index.html'), 'utf8')
    const out = cspMetaTag(html)
    const meta = out.indexOf('http-equiv="Content-Security-Policy"')
    expect(meta).toBeGreaterThan(0)
    expect(meta).toBeLessThan(out.indexOf('<script'))
    const theme = /<script>([\s\S]*?)<\/script>/.exec(html)![1]
    const hash = createHash('sha256').update(theme).digest('base64')
    expect(out).toContain(`'sha256-${hash}'`)
  })
})
