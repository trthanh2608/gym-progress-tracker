import { useRef, useState } from 'react'
import { register } from '../services/api'
import { validateRegistration } from '../utils/authValidation'
import AuthField from './AuthField'

const emptyValues = { username: '', email: '', password: '', confirmPassword: '' }

function Register({ onRegistered, onShowLogin }) {
  const [values, setValues] = useState(emptyValues)
  const [errors, setErrors] = useState({})
  const [error, setError] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inFlight = useRef(false)

  function handleChange(event) {
    const { name, value } = event.target
    setValues((previous) => ({ ...previous, [name]: value }))
    setErrors((previous) => ({ ...previous, [name]: undefined,
      ...(name === 'password' ? { confirmPassword: undefined } : {}) }))
    setError('')
  }

  async function handleSubmit(event) {
    event.preventDefault()
    if (inFlight.current) return
    const validation = validateRegistration(values)
    setErrors(validation)
    setError('')
    if (Object.keys(validation).length) {
      event.currentTarget.elements.namedItem(Object.keys(validation)[0])?.focus()
      return
    }

    inFlight.current = true
    setSubmitting(true)
    try {
      await register(values)
      setValues(emptyValues)
      onRegistered()
    } catch (err) {
      setError(err instanceof TypeError
        ? 'Cannot reach the server. Check your connection and try again.'
        : err.message || 'Unable to create your account. Please try again.')
      setValues((previous) => ({ ...previous, password: '', confirmPassword: '' }))
    } finally {
      inFlight.current = false
      setSubmitting(false)
    }
  }

  return (
    <main className="auth-card" aria-labelledby="register-title">
      <h2 id="register-title">Create your account</h2>
      <p className="auth-intro">Start building your training routine.</p>
      {error && <p className="error-message" role="alert">{error}</p>}
      <form onSubmit={handleSubmit} noValidate aria-busy={submitting}>
        <fieldset className="auth-fields" disabled={submitting}>
          <legend className="auth-sr-only">Account details</legend>
          <AuthField id="register-username" name="username" label="Username" type="text"
            autoComplete="username" autoCapitalize="none" spellCheck={false}
            value={values.username} onChange={handleChange} error={errors.username} />
          <AuthField id="register-email" name="email" label="Email" type="email"
            autoComplete="email" autoCapitalize="none" spellCheck={false}
            value={values.email} onChange={handleChange} error={errors.email} />
          <AuthField id="register-password" name="password" label="Password" type="password"
            autoComplete="new-password" value={values.password} onChange={handleChange}
            error={errors.password} hint="At least 8 characters; up to 72 UTF-8 bytes. Some characters use more than one byte." />
          <AuthField id="register-confirm-password" name="confirmPassword" label="Confirm password" type="password"
            autoComplete="new-password" value={values.confirmPassword}
            onChange={handleChange} error={errors.confirmPassword} />
          <button type="submit" className="auth-primary" disabled={submitting}>
            {submitting ? 'Creating account…' : 'Create account'}
          </button>
        </fieldset>
      </form>
      <p className="auth-switch">Already have an account?{' '}
        <button type="button" className="auth-link" onClick={onShowLogin} disabled={submitting}>
          Sign in
        </button>
      </p>
    </main>
  )
}

export default Register
