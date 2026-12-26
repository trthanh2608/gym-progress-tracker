import assert from 'node:assert/strict'
import test from 'node:test'
import {
  THEME_STORAGE_KEY,
  applyTheme,
  cycleTheme,
  getThemeLabel,
  readStoredTheme,
} from '../src/utils/theme.js'

test('cycleTheme rotates system -> dark -> light -> system', () => {
  assert.equal(cycleTheme('system'), 'dark')
  assert.equal(cycleTheme('dark'), 'light')
  assert.equal(cycleTheme('light'), 'system')
  assert.equal(getThemeLabel('system'), 'Auto')
  assert.equal(getThemeLabel('dark'), 'Dark')
  assert.equal(getThemeLabel('light'), 'Light')
})

test('applyTheme and readStoredTheme sync dataset and localStorage safely', () => {
  const originalStorage = globalThis.localStorage
  const store = new Map()
  globalThis.localStorage = {
    getItem: (key) => (store.has(key) ? store.get(key) : null),
    setItem: (key, value) => store.set(key, String(value)),
    removeItem: (key) => store.delete(key),
  }
  const dataset = {}
  const root = {
    dataset,
    removeAttribute(name) {
      if (name === 'data-theme') delete dataset.theme
    },
  }

  try {
    assert.equal(readStoredTheme(), 'system')
    applyTheme('dark', root)
    assert.equal(dataset.theme, 'dark')
    assert.equal(store.get(THEME_STORAGE_KEY), 'dark')
    assert.equal(readStoredTheme(), 'dark')

    applyTheme('light', root)
    assert.equal(dataset.theme, 'light')
    assert.equal(store.get(THEME_STORAGE_KEY), 'light')

    applyTheme('system', root)
    assert.equal(dataset.theme, undefined)
    assert.equal(store.has(THEME_STORAGE_KEY), false)

    store.set(THEME_STORAGE_KEY, 'invalid')
    assert.equal(readStoredTheme(), 'system')
  } finally {
    globalThis.localStorage = originalStorage
  }
})
