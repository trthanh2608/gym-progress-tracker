import { useRef, useState } from 'react'
import { getCurrentUser, login } from '../services/api'
import { validateLogin } from '../utils/authValidation'
import AuthField from './AuthField'

function Login({ onAuthenticated, onShowRegister, notice }) {
  const [values, setValues] = useState({ username: '', password: '' })
  const [errors, setErrors] = useState({})
  const [error, setError] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inFlight = useRef(false)

  function handleChange(event) {
    const { name, value } = event.target
    setValues((previous) => ({ ...previous, [name]: value }))
    setErrors((previous) => ({ ...previous, [name]: undefined }))
    setError('')
  }

  async function handleSubmit(event) {
    event.preventDefault()
    if (inFlight.current) return
    const validation = validateLogin(values)
    setErrors(validation)
    setError('')
    if (Object.keys(validation).length) {
      event.currentTarget.elements.namedItem(Object.keys(validation)[0])?.focus()
      return
    }

    inFlight.current = true
    setSubmitting(true)
    try {
      await login(values)
      const user = await getCurrentUser()
      if (!user) {
        throw new Error('Sign-in could not be confirmed. Check that session cookies are allowed and try again.')
      }
      setValues({ username: '', password: '' })
      onAuthenticated(user)
    } catch (err) {
      setError(err instanceof TypeError
        ? 'Cannot reach the server. Check your connection and try again.'
        : err.message || 'Unable to sign in. Please try again.')
      setValues((previous) => ({ ...previous, password: '' }))
    } finally {
      inFlight.current = false
      setSubmitting(false)
    }
  }

  return (
    <main className="auth-card" aria-labelledby="login-title">
      <h2 id="login-title">Welcome back</h2>
      <p className="auth-intro">Sign in to continue tracking your progress.</p>
      {notice && <p className={notice.expired ? 'auth-intro' : 'auth-success'} role="status">{notice.message}</p>}
      {error && <p className="error-message" role="alert">{error}</p>}
      <form onSubmit={handleSubmit} noValidate aria-busy={submitting}>
        <fieldset className="auth-fields" disabled={submitting}>
          <legend className="auth-sr-only">Sign-in details</legend>
          <AuthField id="login-username" name="username" label="Username" type="text"
            autoComplete="username" autoCapitalize="none" spellCheck={false}
            value={values.username} onChange={handleChange} error={errors.username} />
          <AuthField id="login-password" name="password" label="Password" type="password"
            autoComplete="current-password" value={values.password}
            onChange={handleChange} error={errors.password} />
          <button type="submit" className="auth-primary" disabled={submitting}>
            {submitting ? 'Signing in…' : 'Sign in'}
          </button>
        </fieldset>
      </form>
      <p className="auth-switch">New here?{' '}
        <button type="button" className="auth-link" onClick={onShowRegister} disabled={submitting}>
          Create an account
        </button>
      </p>
    </main>
  )
}

export default Login
