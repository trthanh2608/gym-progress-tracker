function AuthField({ id, label, error, hint, ...inputProps }) {
  const description = [hint && `${id}-hint`, error && `${id}-error`].filter(Boolean).join(' ')

  return (
    <div className="auth-field">
      <label htmlFor={id}>{label}</label>
      <input
        {...inputProps}
        id={id}
        className="auth-input"
        aria-invalid={Boolean(error)}
        aria-describedby={description || undefined}
        required
      />
      {hint && <p id={`${id}-hint`} className="auth-hint">{hint}</p>}
      {error && <p id={`${id}-error`} className="auth-field-error">{error}</p>}
    </div>
  )
}

export default AuthField
