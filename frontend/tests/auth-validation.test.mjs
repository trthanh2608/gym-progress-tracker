import assert from 'node:assert/strict'
import test from 'node:test'
import { validateLogin, validateRegistration } from '../src/utils/authValidation.js'

const valid = { username: ' student ', email: ' student@example.com ', password: 'Synthetic8!', confirmPassword: 'Synthetic8!' }

test('registration accepts valid fields and Unicode passwords measured in code points', () => {
  assert.deepEqual(validateRegistration(valid), {})
  const password = '🏋'.repeat(8)
  assert.deepEqual(validateRegistration({ ...valid, password, confirmPassword: password }), {})
})

test('login rejects blank fields but preserves the backend policy for short legacy inputs', () => {
  const errors = validateLogin({ username: ' ', password: ' ' })
  assert.ok(errors.username)
  assert.ok(errors.password)
  assert.deepEqual(validateLogin({ username: 'student', password: 'short' }), {})
})

test('registration checks every required field', () => {
  assert.deepEqual(Object.keys(validateRegistration({ username: '', email: '', password: '', confirmPassword: '' })).sort(),
    ['confirmPassword', 'email', 'password', 'username'])
})

test('registration rejects invalid emails, short passwords, and mismatched confirmation', () => {
  assert.ok(validateRegistration({ ...valid, email: 'not-an-email' }).email)
  assert.ok(validateRegistration({ ...valid, password: 'short', confirmPassword: 'short' }).password)
  assert.ok(validateRegistration({ ...valid, confirmPassword: 'different' }).confirmPassword)
})

test('BCrypt boundaries count UTF-8 bytes, not JavaScript string length', () => {
  for (const password of ['a'.repeat(72), '界'.repeat(24), '🏋'.repeat(18)]) {
    assert.deepEqual(validateRegistration({ ...valid, password, confirmPassword: password }), {})
  }
  for (const password of ['a'.repeat(73), '界'.repeat(25), '🏋'.repeat(19)]) {
    assert.match(validateRegistration({ ...valid, password, confirmPassword: password }).password, /72 UTF-8 bytes/)
    assert.match(validateLogin({ username: valid.username, password }).password, /72 UTF-8 bytes/)
  }
})

test('registration requires eight code points, not eight UTF-16 code units', () => {
  const password = '🏋'.repeat(4)
  assert.match(validateRegistration({ ...valid, password, confirmPassword: password }).password, /at least 8/)
})

test('username and email lengths respect backend constraints', () => {
  assert.ok(validateRegistration({ ...valid, username: 'u'.repeat(256) }).username)
  assert.ok(validateRegistration({ ...valid, email: `${'e'.repeat(250)}@example.com` }).email)
})
