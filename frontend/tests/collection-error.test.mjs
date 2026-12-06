import assert from 'node:assert/strict'
import test from 'node:test'
import { formatCollectionError } from '../src/hooks/useTrackerCollection.js'

test('formatCollectionError normalizes network TypeError into a friendly message', () => {
  assert.equal(
    formatCollectionError(new TypeError('Failed to fetch')),
    'Cannot reach the server. Check your connection and try again.',
  )
  assert.equal(
    formatCollectionError(new TypeError('Load failed')),
    'Cannot reach the server. Check your connection and try again.',
  )
})

test('formatCollectionError preserves server error messages and provides a safe fallback', () => {
  assert.equal(
    formatCollectionError(new Error('Failed to fetch workout history: 503 Service Unavailable')),
    'Failed to fetch workout history: 503 Service Unavailable',
  )
  assert.equal(formatCollectionError(new Error('')), 'The request failed.')
  assert.equal(formatCollectionError(null), 'The request failed.')
})
