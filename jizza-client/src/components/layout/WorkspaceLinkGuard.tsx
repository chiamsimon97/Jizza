import { useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useQueryClient } from '@tanstack/react-query'
import { ArrowLeftRight } from 'lucide-react'
import { useAuthorization } from '@/auth/useAuthorization'
import { applySnapshot } from '@/auth/useSwitchAccount'
import { meApi } from '@/api/me'
import { Button } from '@/components/ui/Button'

/**
 * A link can name the account it belongs to with `?ws=<account id>` (Blueprint 3.4 and 7.4). When that
 * is not the active account, the page says so and offers to switch, instead of quietly showing the
 * active account's version of the page. Switching keeps the person on the page the link names.
 */
export function WorkspaceLinkGuard() {
  const location = useLocation()
  const navigate = useNavigate()
  const qc = useQueryClient()
  const { data: snapshot } = useAuthorization()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const params = new URLSearchParams(location.search)
  const ws = params.get('ws')
  if (!ws || !snapshot) return null
  const without = () => {
    params.delete('ws')
    const q = params.toString()
    return `${location.pathname}${q ? `?${q}` : ''}${location.hash}`
  }
  if (snapshot.activeWorkspace.id === ws) return null
  const target = snapshot.workspaces.find(w => w.id === ws)
  const stay = () => navigate(without(), { replace: true })
  const switchTo = async () => {
    setBusy(true)
    setError(null)
    try {
      applySnapshot(qc, await meApi.switchWorkspace(ws))
      navigate(without(), { replace: true })
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not switch')
    } finally {
      setBusy(false)
    }
  }
  return (
    <div role="alert" className="flex flex-wrap items-center gap-3 border-b border-amber-200 bg-amber-50 px-4 py-2 text-sm text-amber-900 dark:border-amber-800 dark:bg-amber-900/20 dark:text-amber-200">
      <ArrowLeftRight className="h-4 w-4 shrink-0" aria-hidden />
      {target
        ? <span className="min-w-0 flex-1">This link belongs to <strong>{target.name}</strong>, but you are in <strong>{snapshot.activeWorkspace.name}</strong>.</span>
        : <span className="min-w-0 flex-1">This link belongs to an account you are not a member of. You are in <strong>{snapshot.activeWorkspace.name}</strong>.</span>}
      {target && <Button size="sm" loading={busy} onClick={() => void switchTo()}>Switch to {target.name}</Button>}
      <Button size="sm" variant="ghost" onClick={stay}>Stay here</Button>
      {error && <span className="text-red-600">{error}</span>}
    </div>
  )
}

/** Adds the account a link belongs to, so opening it from another account asks to switch. */
export function withWorkspace(path: string, workspaceId?: string | null): string {
  if (!workspaceId) return path
  return `${path}${path.includes('?') ? '&' : '?'}ws=${encodeURIComponent(workspaceId)}`
}
