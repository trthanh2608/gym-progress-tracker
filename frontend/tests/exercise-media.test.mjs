import assert from 'node:assert/strict'
import { existsSync, readFileSync, statSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import test from 'node:test'
import { fileURLToPath } from 'node:url'

const testDir = dirname(fileURLToPath(import.meta.url))
const mediaSourcePath = resolve(testDir, '../src/utils/exerciseMedia.js')
const mediaSource = readFileSync(mediaSourcePath, 'utf8')

const CATALOG_EXERCISES = [
  'Barbell Back Squat',
  'Romanian Deadlift',
  'Barbell Bench Press',
  'Dumbbell Shoulder Press',
  'Lat Pulldown',
  'Seated Cable Row',
  'Dumbbell Biceps Curl',
  'Cable Triceps Pushdown',
  'Cable Crunch',
]

test('all static exercise illustration imports exist and are non-empty', () => {
  const importPaths = [...mediaSource.matchAll(/from\s+'(\.\.\/assets\/exercises\/[^']+)'/g)]
    .map((match) => match[1])
  assert.equal(importPaths.length, 9)
  for (const relPath of importPaths) {
    const absPath = resolve(dirname(mediaSourcePath), relPath)
    assert.ok(existsSync(absPath), `Missing exercise asset: ${relPath}`)
    assert.ok(statSync(absPath).size > 10_000, `Unexpectedly small asset: ${relPath}`)
  }
})

test('exerciseMedia maps every seeded catalog exercise name', () => {
  for (const name of CATALOG_EXERCISES) {
    const key = name.trim().toLowerCase()
    assert.ok(
      mediaSource.includes(`'${key}':`),
      `exerciseMedia.js is missing mapping for "${name}"`,
    )
  }
})
