import assert from 'node:assert/strict'
import test from 'node:test'
import { DEFAULT_SECTION, SECTIONS, parseSectionFromHash, sectionHash } from '../src/utils/navigation.js'

test('SECTIONS defines all five tracker sections with unique hashes', () => {
  assert.equal(DEFAULT_SECTION, 'overview')
  assert.deepEqual(
    SECTIONS.map((section) => [section.id, section.label, section.hash]),
    [
      ['overview', 'Overview', '#/overview'],
      ['workouts', 'Workouts', '#/workouts'],
      ['nutrition', 'Nutrition', '#/nutrition'],
      ['body-weight', 'Body Weight', '#/body-weight'],
      ['progress', 'Progress', '#/progress'],
    ],
  )
})

test('parseSectionFromHash accepts valid section hashes and normalizes casing/trailing slashes', () => {
  assert.equal(parseSectionFromHash('#/overview'), 'overview')
  assert.equal(parseSectionFromHash('#/workouts'), 'workouts')
  assert.equal(parseSectionFromHash('#/nutrition'), 'nutrition')
  assert.equal(parseSectionFromHash('#/body-weight'), 'body-weight')
  assert.equal(parseSectionFromHash('#/progress'), 'progress')

  assert.equal(parseSectionFromHash('#/Workouts/'), 'workouts')
  assert.equal(parseSectionFromHash(' #/NUTRITION '), 'nutrition')
  assert.equal(parseSectionFromHash('#/progress?range=30d'), 'progress')
  assert.equal(parseSectionFromHash('#body-weight'), 'body-weight')
})

test('parseSectionFromHash falls back cleanly to overview for empty or unknown hashes', () => {
  for (const candidate of [undefined, null, '', '#', '#/', '#/unknown', '#/settings/profile', '#/workouts/extra']) {
    assert.equal(parseSectionFromHash(candidate), DEFAULT_SECTION)
  }
})

test('sectionHash formats canonical hashes and falls back on invalid section ids', () => {
  assert.equal(sectionHash('overview'), '#/overview')
  assert.equal(sectionHash('body-weight'), '#/body-weight')
  assert.equal(sectionHash('unknown'), '#/overview')
})
