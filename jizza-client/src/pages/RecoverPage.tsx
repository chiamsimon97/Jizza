import { FormEvent, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { authApi } from '@/api/auth'
import { Button } from '@/components/ui/Button'
import { Input } from '@/components/ui/Input'
import { AuthLayout } from '@/components/layout/AuthLayout'

const linkClass = 'font-medium text-brand-600 transition-colors hover:text-brand-700 hover:underline dark:text-brand-400 dark:hover:text-brand-300'

/**
 * Reset your password in two steps on one page. The server emails a code (valid for 30 minutes), so
 * the page asks for the email, then for the code and a new password. `?code=` fills the code in.
 * Before, the page stopped after sending the email and nothing in the app could use the code.
 */
export function RecoverPage() {
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const [email, setEmail] = useState('')
  const [step, setStep] = useState<'email' | 'code'>(params.get('code') ? 'code' : 'email')
  const [code, setCode] = useState(params.get('code') ?? '')
  const [password, setPassword] = useState('')
  const [repeat, setRepeat] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')

  async function sendCode(e: FormEvent) {
    e.preventDefault()
    setError('')
    setLoading(true)
    try {
      await authApi.requestReset(email)
      setStep('code')
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : 'That did not go through. Try again.')
    } finally {
      setLoading(false)
    }
  }

  async function reset(e: FormEvent) {
    e.preventDefault()
    setError('')
    if (password !== repeat) { setError('The new passwords do not match.'); return }
    setLoading(true)
    try {
      await authApi.completeReset(code.trim(), password)
      navigate('/login', { replace: true, state: { notice: 'Password changed. Sign in with your new password.' } })
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : 'That code did not work. Check it, or get a new one.')
    } finally {
      setLoading(false)
    }
  }

  return (
    <AuthLayout>
      <h1 className="mb-2 text-center text-2xl font-bold tracking-tight text-gray-900 dark:text-gray-100">Reset your password</h1>
      {step === 'email' ? (
        <>
          <p className="text-center text-sm text-gray-500 dark:text-gray-400">We'll email you a code to set a new password.</p>
          <form onSubmit={sendCode} className="mt-8 flex flex-col gap-4">
            <Input label="Email" type="email" autoComplete="email" required value={email} onChange={e => setEmail(e.target.value)} />
            {error && <p role="alert" className="text-sm text-bad">{error}</p>}
            <Button type="submit" loading={loading}>Email me a code</Button>
          </form>
          <p className="mt-4 text-center text-sm text-gray-500">
            Already have a code? <button type="button" className={linkClass} onClick={() => setStep('code')}>Enter it</button>
          </p>
        </>
      ) : (
        <>
          <p className="text-center text-sm text-gray-500 dark:text-gray-400">
            {email ? <>If {email} has an account, a code is on its way. </> : null}The code works for 30 minutes.
          </p>
          <form onSubmit={reset} className="mt-8 flex flex-col gap-4">
            <Input label="Code from the email" autoComplete="one-time-code" required value={code} onChange={e => setCode(e.target.value)} />
            <Input label="New password" type="password" autoComplete="new-password" required minLength={12} value={password}
              onChange={e => setPassword(e.target.value)} hint="At least 12 characters, mixing three of: upper case, lower case, digits, symbols." />
            <Input label="Repeat new password" type="password" autoComplete="new-password" required value={repeat} onChange={e => setRepeat(e.target.value)} />
            {error && <p role="alert" className="text-sm text-bad">{error}</p>}
            <Button type="submit" loading={loading}>Set new password</Button>
          </form>
          <p className="mt-4 text-center text-sm text-gray-500">
            No code? <button type="button" className={linkClass} onClick={() => { setError(''); setStep('email') }}>Send a new one</button>
          </p>
        </>
      )}
      <p className="mt-6 text-center text-sm text-gray-500">
        <Link to="/login" className={linkClass}>Back to sign in</Link>
      </p>
    </AuthLayout>
  )
}
