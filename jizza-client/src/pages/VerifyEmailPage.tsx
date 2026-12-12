import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { authApi } from '@/api/auth'
import { AuthLayout } from '@/components/layout/AuthLayout'
import { Spinner } from '@/components/ui/Spinner'

const linkClass = 'font-medium text-brand-600 transition-colors hover:text-brand-700 hover:underline dark:text-brand-400 dark:hover:text-brand-300'

/**
 * Opened from the "Confirm your email" message. The token follows a `#`, so it never reaches a
 * server log; the page posts it back once and then removes it from the address bar.
 */
export function VerifyEmailPage() {
  const [state, setState] = useState<'working' | 'done' | 'failed'>('working')
  const [error, setError] = useState('')
  const sent = useRef(false)

  useEffect(() => {
    if (sent.current) return
    sent.current = true
    const token = window.location.hash.replace(/^#/, '')
    window.history.replaceState(null, '', window.location.pathname)
    if (!token) { setState('failed'); setError('This link is incomplete. Open it again from the email.'); return }
    authApi.verifyEmail(token)
      .then(() => setState('done'))
      .catch((err: unknown) => {
        setState('failed')
        setError(err instanceof Error ? err.message : 'That link did not work.')
      })
  }, [])

  return (
    <AuthLayout>
      <h1 className="mb-2 text-center text-2xl font-bold tracking-tight text-gray-900 dark:text-gray-100">Confirm your email</h1>
      {state === 'working' && <div className="flex justify-center py-6"><Spinner /></div>}
      {state === 'done' && (
        <p className="text-center text-sm text-gray-600 dark:text-gray-300">
          Your email is confirmed. Invitations sent to it will now reach you. <Link to="/" className={linkClass}>Continue to Jizza</Link>
        </p>
      )}
      {state === 'failed' && (
        <p role="alert" className="text-center text-sm text-bad">
          {error} You can ask for a new link on the Security page once you're signed in.
        </p>
      )}
    </AuthLayout>
  )
}
