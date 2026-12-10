import '@testing-library/jest-dom/vitest'
import { afterEach } from 'vitest'
import { cleanup, configure } from '@testing-library/react'

// The Mac CI runner is busy enough that large screens can take over a second to
// render, which is testing-library's default wait. Give findBy/waitFor longer.
configure({ asyncUtilTimeout: 4000 })

afterEach(() => {
  cleanup()
  try { sessionStorage.clear() } catch { /* storage may be unavailable */ }
})
