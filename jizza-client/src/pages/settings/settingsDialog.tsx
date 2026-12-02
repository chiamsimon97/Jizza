import { createContext, type ReactNode, useCallback, useContext, useMemo, useRef, useState } from 'react'
import { type Location, useLocation, useNavigate } from 'react-router-dom'
import { isSettingsPath } from '@/components/layout/navigation'

/**
 * Settings opens as a dialog over the page the person was on. The app's routes render at the page
 * behind while the address is a Settings section, and the dialog renders at the real address, so
 * every link to /settings/…, /connectors or /guardrails still opens that section.
 */
interface SettingsDialogState {
  /** The address the dialog's own routes render at: the real one. */
  location: Location
  /** Closes the dialog by going back to the page behind it. */
  close: () => void
  /** For an address opened directly: the page to show behind the dialog once it is known. */
  setFallback: (path: string) => void
  /** Whether a page from this visit is behind the dialog (false when Settings was opened by its address). */
  hasPageBehind: boolean
}

const SettingsDialogContext = createContext<SettingsDialogState | null>(null)

/**
 * Remembers the last page that wasn't Settings and gives the app's routes that address while
 * Settings is open, so the page behind stays as it was. Returns the location the routes render at.
 */
export function useSettingsBackdrop(): { routesLocation: Location; settingsOpen: boolean; state: SettingsDialogState } {
  const location = useLocation()
  const navigate = useNavigate()
  const settingsOpen = isSettingsPath(location.pathname)
  const behind = useRef<Location | null>(null)
  const [fallback, setFallbackState] = useState<string | null>(null)
  if (!settingsOpen) behind.current = location

  const routesLocation: Location = settingsOpen
    ? behind.current ?? (fallback ? { ...location, pathname: fallback, search: '', hash: '', state: null } : location)
    : location

  const close = useCallback(() => {
    const to = behind.current
    if (to) navigate({ pathname: to.pathname, search: to.search, hash: to.hash }, { state: to.state })
    else navigate(fallback ?? '/')
  }, [navigate, fallback])
  const setFallback = useCallback((path: string) => {
    setFallbackState(prev => (prev === path ? prev : path))
  }, [])

  const hasPageBehind = behind.current !== null
  const state = useMemo(() => ({ location, close, setFallback, hasPageBehind }),
    [location, close, setFallback, hasPageBehind])
  return { routesLocation, settingsOpen, state }
}

export function SettingsDialogProvider({ value, children }: { value: SettingsDialogState; children: ReactNode }) {
  return <SettingsDialogContext.Provider value={value}>{children}</SettingsDialogContext.Provider>
}

/** The dialog's state. Outside the app (in a test of the dialog alone) closing goes to Chat. */
export function useSettingsDialog(): SettingsDialogState {
  const ctx = useContext(SettingsDialogContext)
  const location = useLocation()
  const navigate = useNavigate()
  return ctx ?? { location, close: () => navigate('/chat'), setFallback: () => {}, hasPageBehind: false }
}
