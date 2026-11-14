function validateCredentials({ username, password }) {
  const errors = {}
  if (!username.trim()) errors.username = 'Enter your username.'
  else if (username.trim().length > 255) errors.username = 'Use 255 characters or fewer.'

  if (!password.trim()) errors.password = 'Enter your password.'
  else if (new TextEncoder().encode(password).length > 72) {
    errors.password = 'Your password must be 72 UTF-8 bytes or fewer.'
  }
  return errors
}

export function validateLogin(values) {
  return validateCredentials(values)
}

export function validateRegistration(values) {
  const errors = validateCredentials(values)
  const email = values.email.trim()
  if (!email) errors.email = 'Enter your email address.'
  else if (email.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    errors.email = 'Enter a valid email address.'
  }
  if (!errors.password && Array.from(values.password).length < 8) {
    errors.password = 'Use at least 8 characters.'
  }
  if (!values.confirmPassword) errors.confirmPassword = 'Confirm your password.'
  else if (values.password !== values.confirmPassword) errors.confirmPassword = 'Passwords must match.'
  return errors
}
